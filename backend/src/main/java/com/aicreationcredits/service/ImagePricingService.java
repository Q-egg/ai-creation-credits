package com.aicreationcredits.service;

import cn.hutool.core.util.StrUtil;
import cn.hutool.crypto.digest.DigestUtil;
import cn.hutool.json.JSONUtil;
import com.aicreationcredits.client.PromptRewriteClient;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.infra.RedisIdWorker;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.vo.ImageEstimateVO;
import com.aicreationcredits.vo.MembershipVO;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class ImagePricingService {

    private static final int[] WEIGHTS = {25, 25, 20, 20, 10};
    private static final int[] PERCENT = {100, 125, 150, 200};
    private static final int TTL = 300;
    private static final String EXPIRED = "报价已失效，请重新预估";

    private final MembershipsService memberships;
    private final ImageGenerationProperties properties;
    private final PromptRewriteClient client;
    private final ICreditsClaimService credits;
    private final StringRedisTemplate redis;
    private final RedisIdWorker ids;

    public Result<ImageEstimateVO> quote(ImageTask task, boolean estimating) {
        String modelCode = task.getModelCode();
        String prompt = task.getPrompt();
        String estimateId = task.getEstimateId();
        if (!estimating && StrUtil.isBlank(estimateId)) {
            return Result.fail(EXPIRED);
        }
        if (StrUtil.isBlank(modelCode) || !properties.getModels().containsKey(modelCode)) {
            return Result.fail("生图模型无效");
        }
        Result<MembershipVO> membership = memberships.getMyMembership();
        if (!membership.getSuccess()) {
            return Result.fail(membership.getErrorMsg());
        }
        if (!membership.getData().getAllowedModels().contains(modelCode)) {
            return Result.fail("max".equals(modelCode) ? "Max 仅限专业会员使用" : "High 仅限有效会员使用");
        }

        if (!membership.getData().getAllowedQualities().contains(task.getQuality())) {
            return Result.fail("2K 仅限创作会员及专业会员使用");
        }

        // 来源为空表示新建，仅有来源表示整组重生成，同时有根任务表示补图。
        long userId = task.getUserId();
        String parameters = JSONUtil.toJsonStr(new Object[]{modelCode, task.getAspectRatio(), task.getQuality(),
                task.getImageCount(), task.getReferenceFileIds(), task.getReferencePoints(),
                task.getRootTaskId(), task.getRetrySourceTaskId(), task.getRemixImageId(), prompt});
        String key = "image:estimate:" + userId + ":" + DigestUtil.sha256Hex(parameters);
        String cached = redis.opsForValue().get(key);
        if (estimating && cached == null) {
            ImageEstimateVO quote = calculateWithScores(properties.resolveModel(modelCode).getCostPoints(),
                    client.score(prompt), task);
            quote.setEstimateId(String.valueOf(ids.nextId("image:estimate")));
            quote.setModelCode(modelCode);
            // 并发询价只保留第一份，不延长已有报价。
            redis.opsForValue().setIfAbsent(key, JSONUtil.toJsonStr(quote), TTL, TimeUnit.SECONDS);
            cached = redis.opsForValue().get(key);
        }
        if (cached == null) {
            return Result.fail(EXPIRED);
        }
        ImageEstimateVO quote = JSONUtil.toBean(cached, ImageEstimateVO.class);
        if (!estimating) {
            return estimateId.equals(quote.getEstimateId()) ? Result.ok(quote) : Result.fail(EXPIRED);
        }
        Long remaining = redis.getExpire(key, TimeUnit.MILLISECONDS);
        if (remaining == null || remaining <= 0) {
            return Result.fail(EXPIRED);
        }
        quote.setExpiresIn((remaining + 999) / 1000);
        quote.setAvailablePoints(credits.queryBalance(userId).getAvailablePoints());
        return Result.ok(quote);
    }

    static int complexity(JsonNode scores, String prompt) {
        Integer level = scoredLevel(scores);
        return level == null ? byLength(prompt) : level;
    }

    static Integer scoredLevel(JsonNode scores) {
        if (scores == null || !scores.isArray() || scores.size() != WEIGHTS.length) {
            return null;
        }
        int total = 0;
        for (int i = 0; i < WEIGHTS.length; i++) {
            JsonNode score = scores.get(i);
            if (!score.isInt() || score.intValue() < 0 || score.intValue() > 4) {
                return null;
            }
            total += WEIGHTS[i] * score.intValue();
        }
        return Math.min(4, 1 + total / 100);
    }

    private static int byLength(String prompt) {
        int length = prompt.codePointCount(0, prompt.length());
        return length <= 30 ? 1 : length <= 100 ? 2 : length <= 200 ? 3 : 4;
    }

    static ImageEstimateVO calculateWithScores(int base, JsonNode scores, ImageTask task) {
        Integer level = scoredLevel(scores);
        ImageEstimateVO quote = calculate(base, level == null ? byLength(task.getPrompt()) : level, task);
        quote.setFallbackPricing(level == null);
        return quote;
    }

    static ImageEstimateVO calculate(int base, int level, ImageTask task) {
        int percent = PERCENT[level - 1];
        ImageEstimateVO quote = new ImageEstimateVO();
        quote.setBasePoints(base);
        quote.setComplexityLevel(level);
        quote.setComplexityFactor(percent / 100.0);
        int quality = "2K".equals(task.getQuality()) ? 150 : 100;
        quote.setQuality(task.getQuality());
        quote.setQualityFactor(quality / 100.0);
        quote.setUnitPoints((base * percent * quality + 9999) / 10000);
        quote.setReferencePoints(task.getReferencePoints());
        quote.setImageCount(task.getImageCount());
        quote.setCostPoints(quote.getUnitPoints() * task.getImageCount() + task.getReferencePoints());
        return quote;
    }
}
