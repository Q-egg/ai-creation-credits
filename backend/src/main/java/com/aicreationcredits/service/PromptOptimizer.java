package com.aicreationcredits.service;

import cn.hutool.core.util.StrUtil;
import com.aicreationcredits.client.PromptRewriteClient;
import com.aicreationcredits.client.ProviderFailure;
import com.aicreationcredits.config.PromptRewriteProperties;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
@RequiredArgsConstructor
public class PromptOptimizer {

    private final PromptRewriteProperties properties;
    private final PromptRewriteClient client;
    private final ModelCalls calls;

    // 只有改写超时才重试一次；返回 null 时由消费者使用用户的原文。
    public String optimize(long userId, long taskId, String original) {
        if (StrUtil.isBlank(original) || !properties.isEnabled() || !properties.isConfigured()) {
            return null;
        }
        for (int attempt = 1; attempt <= 2; attempt++) {
            long start = System.nanoTime();
            try {
                String text = cleanup(calls.text("rewrite", userId, taskId, () -> client.rewritePrompt(original)));
                if (text == null) {
                    log.warn("提示词改写结果无效，回退原文，taskId={}，attempt={}，elapsedMs={}",
                            taskId, attempt, (System.nanoTime() - start) / 1_000_000);
                } else {
                    log.info("提示词改写成功，taskId={}，attempt={}，elapsedMs={}，原文 {} 字，改写 {} 字",
                            taskId, attempt, (System.nanoTime() - start) / 1_000_000,
                            original.codePointCount(0, original.length()), text.codePointCount(0, text.length()));
                }
                return text;
            } catch (RuntimeException e) {
                boolean retry = attempt == 1 && ProviderFailure.isRequestTimeout(e);
                log.warn("提示词改写失败，{}，taskId={}，attempt={}，elapsedMs={}，error={}",
                        retry ? "超时重试一次" : "回退原文", taskId, attempt,
                        (System.nanoTime() - start) / 1_000_000, ProviderFailure.describe(e));
                if (!retry) return null;
            }
        }
        return null;
    }

    private String cleanup(String raw) {
        String text = raw == null ? "" : raw;
        text = text.replaceAll("^```[a-zA-Z]*\\s*", "");
        text = text.replaceAll("```\\s*$", "");
        text = text.replaceAll("^(改写后的?提示词|优化后的?提示词)[:：]\\s*", "");
        text = text.replaceAll("\\s+", " ").trim();
        if (text.isEmpty() || text.startsWith("抱歉") || text.startsWith("无法")) {
            return null;
        }
        int max = properties.getMaxOutputChars();
        if (max > 0 && text.codePointCount(0, text.length()) > max) {
            text = text.substring(0, text.offsetByCodePoints(0, max));
        }
        return text;
    }
}
