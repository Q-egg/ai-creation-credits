package com.aicreationcredits.mq;

import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.config.TrafficProtection;
import com.aicreationcredits.infra.TrafficGate;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.infra.RedisIdWorker;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.service.ImageFileService;
import com.aicreationcredits.service.PromptOptimizer;
import com.aicreationcredits.mapper.ImageTaskMapper;
import com.aicreationcredits.service.ImageTaskSettlement;
import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.client.QwenImageClient;
import com.aicreationcredits.client.ProviderFailure;
import com.fasterxml.jackson.databind.JsonNode;
import com.aicreationcredits.vo.ImageTaskProgressVO;
import org.springframework.context.ApplicationEventPublisher;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static com.aicreationcredits.constants.ImageTaskConstants.*;
import static com.aicreationcredits.constants.RedisConstants.IMAGE_TASK_ID_PREFIX;
import static com.aicreationcredits.constants.MqConstants.IMAGE_TASK_QUEUE;

@Slf4j
@Component
@RequiredArgsConstructor
public class ImageTaskWorker {
    // 结算租约需覆盖下载与上传耗时；租约到期仍未完成的任务由超时扫描兜底退款。
    private static final int SETTLE_LEASE_SECONDS = 120;

    private final ImageTaskMapper mapper;
    private final TaskPublisher publisher;
    private final ImageGenerationProperties properties;
    private final QwenImageClient client;
    private final ImageTaskStorage storage;
    private final ImageTaskSettlement settlement;
    private final PromptOptimizer promptOptimizer;
    private final ImageFileMapper files;
    private final ImageFileService fileService;
    private final RedisIdWorker ids;
    private final TrafficProtection traffic;
    private final ApplicationEventPublisher events;

    @Scheduled(fixedDelayString = "${ai-creation-credits.image-generation.dispatch-scan-interval-ms:5000}")
    public void dispatch() {
        if (!properties.isProviderConfigured() || traffic.getBroker().isOpen() || traffic.getProvider().isOpen()) {
            return;
        }
        int timeout = properties.getTimeoutSeconds();
        for (Long taskId : mapper.findDispatchableTasks(timeout)) {
            if (mapper.reserveDispatch(taskId, properties.getPollIntervalSeconds(), timeout) == 1) {
                publisher.send("", IMAGE_TASK_QUEUE, taskId.toString());
            }
        }
    }

    @Scheduled(fixedDelayString = "${ai-creation-credits.image-generation.expiry-scan-interval-ms:30000}")
    public void expireTasks() {
        if (!properties.isProviderConfigured()) {
            return;
        }
        for (ImageTask task : mapper.findExpiredTasks(properties.getTimeoutSeconds())) {
            try {
                settleTimeout(task);
            } catch (RuntimeException e) {
                log.warn("生图任务超时结算失败，taskId={}", task.getId(), e);
            }
        }
    }

    private void settleTimeout(ImageTask task) {
        if (settlement.finish(task, TASK_TIMED_OUT, List.of(), "生图超时，冻结点数已退回")) {
            log.warn("生图超时已结算，taskId={}，退回点数={}", task.getId(), task.getCostPoints());
        }
    }

    @RabbitListener(queues = IMAGE_TASK_QUEUE, concurrency = "2")
    public void process(String message) {
        if (!properties.isProviderConfigured()) {
            return;
        }
        ImageTask task = mapper.selectById(Long.parseLong(message));
        if (task == null) {
            return;
        }
        boolean queued = task.getStatus() == TASK_QUEUED;
        if (!queued && (task.getStatus() != TASK_RUNNING || task.getProviderTaskId() == null)) {
            return;
        }
        // 熔断时不抢占任务。原有分发扫描会重新投递排队任务和可查询的供应商任务。
        TrafficGate.Permit permit = traffic.getProvider().tryEnter();
        if (permit == null) {
            return;
        }
        boolean failed = false;
        long start = System.nanoTime();
        try {
            if (!queued) {
                poll(task);
                return;
            }
            if (mapper.startTask(task.getId(), properties.getTimeoutSeconds()) != 1) return;
            events.publishEvent(ImageTaskProgressVO.running(task));

            String model = resolveModel(task);
            if (model == null) return;
            String optimized = promptOptimizer.optimize(task.getId(), task.getPrompt());
            List<String> references = signReferences(task);
            if (references == null) return;
            // 改写重试期间任务可能已过期，避免把失效任务发给付费接口。是否解冻仍由数据库条件决定。
            if (task.getCreateTime() != null && !task.getCreateTime().plusSeconds(properties.getTimeoutSeconds())
                    .isAfter(LocalDateTime.now(ZoneOffset.UTC))) {
                settleTimeout(task);
                return;
            }

            start = System.nanoTime();
            String providerTaskId = client.submit(model, optimized == null ? task.getPrompt() : optimized,
                    task.getImageCount(), outputSize(task), references);
            if (mapper.saveProviderTask(task.getId(), providerTaskId, properties.getPollIntervalSeconds()) == 0) {
                log.warn("百炼返回任务号时本地任务状态已变更，跳过重复提交，taskId={}", task.getId());
            }
        } catch (QwenImageClient.SubmissionRejectedException e) {
            failed = e.isServiceFailure();
            log.warn("{}，taskId={}，elapsedMs={}，error={}", e.getMessage(), task.getId(),
                    (System.nanoTime() - start) / 1_000_000, ProviderFailure.describe(e));
            settlement.finish(task, TASK_FAILED, List.of(), e.failureReason());
        } catch (RestClientException e) {
            failed = true;
            // 没有供应商任务号时可能已付费受理，不重复提交，超时扫描负责解冻。
            log.warn("{}，taskId={}，elapsedMs={}，error={}",
                    queued ? "生图提交结果未知，等待超时结算" : "生图查询失败，等待下次查询",
                    task.getId(), (System.nanoTime() - start) / 1_000_000, ProviderFailure.describe(e));
        } finally {
            permit.finish(failed);
        }
    }

    private List<String> signReferences(ImageTask task) {
        List<String> references = new ArrayList<>();
        Date expiration = Date.from(Instant.now().plusSeconds(properties.getTimeoutSeconds()));
        long start = System.nanoTime();
        try {
            for (ImageFile file : files.findReferences(task.getUserId(), task.getId())) {
                references.add(storage.sign(file, expiration));
            }
            return references;
        } catch (RestClientException e) {
            // 签名失败发生在提交前，可以立即解冻。
            log.warn("参考图签名失败，taskId={}，elapsedMs={}，error={}",
                    task.getId(), (System.nanoTime() - start) / 1_000_000, ProviderFailure.describe(e));
            settlement.finish(task, TASK_FAILED, List.of(), "参考图不可用，冻结点数已退回");
            return null;
        }
    }

    private String resolveModel(ImageTask task) {
        if (!properties.getOss().isConfigured()) {
            settlement.finish(task, TASK_FAILED, List.of(), "生图 OSS 存储尚未配置");
            return null;
        }
        if (StringUtils.hasText(task.getProviderModelName())) return task.getProviderModelName();
        ImageGenerationProperties.Model model = properties.resolveModel(task.getModelCode());
        if (model == null || !StringUtils.hasText(model.getModelName())) {
            settlement.finish(task, TASK_FAILED, List.of(), "生图档位当前不可用");
            return null;
        }
        return model.getModelName();
    }

    /**
     * 把百炼的失败码翻译成用户可读的原因。未识别的码不透传给前端，只记日志。
     */
    private String failureReason(ImageTask task, JsonNode result) {
        String code = result.path("code").asText();
        if (!StringUtils.hasText(code)) {
            code = result.path("output").path("code").asText();
        }
        log.warn("百炼生图失败，code={}，taskId={}", code.matches("[a-zA-Z0-9._-]{1,96}") ? code : "unknown", task.getId());
        switch (code) {
            case "IPInfringementSuspect":
                return "提示词涉嫌侵犯版权 IP，冻结点数已退回";
            case "DataInspectionFailed":
            case "InputDataInspectionFailed":
            case "OutputDataInspectionFailed":
            case "OutputDataInspection":
                return "提示词或生成结果未通过内容审核，冻结点数已退回";
            default:
                return "模型未能生成图片，冻结点数已退回";
        }
    }

    private void poll(ImageTask task) {
        try {
            JsonNode result = client.query(task.getProviderTaskId());
            switch (result.path("task_status").asText()) {
                case "SUCCEEDED":
                    saveResults(task, result);
                    break;
                case "FAILED":
                case "CANCELED":
                    settlement.finish(task, TASK_FAILED, List.of(), failureReason(task, result));
                    break;
                default:
                    break;
            }
        } catch (IllegalArgumentException e) {
            log.warn("生图结果无效，等待下一次查询，taskId={}，error={}", task.getId(), ProviderFailure.describe(e));
        }
    }

    static String outputSize(ImageTask task) {
        String size = SIZES.get(task.getAspectRatio());
        if ("1K".equals(task.getQuality())) {
            return size;
        }
        String[] dimensions = size.split("\\*");
        return Integer.parseInt(dimensions[0]) * 2 + "*" + Integer.parseInt(dimensions[1]) * 2;
    }

    private void saveResults(ImageTask task, JsonNode result) {
        List<String> urls = result.path("choices").findValuesAsText("image");
        if (urls.isEmpty()) {
            settlement.finish(task, TASK_FAILED, List.of(), "模型未返回图片，冻结点数已退回");
            return;
        }
        if (mapper.claimSettlement(task.getId(), properties.getTimeoutSeconds(),
                SETTLE_LEASE_SECONDS * task.getImageCount()) == 0) {
            settleTimeout(task);
            return;
        }

        events.publishEvent(ImageTaskProgressVO.receiving(task, 0));
        List<ImageFile> outputs = new ArrayList<>();
        boolean committed = false;
        try {
            for (String url : urls) {
                if (outputs.size() == task.getImageCount()) {
                    break;
                }
                ImageFile file = new ImageFile();
                file.setUserId(task.getUserId());
                file.setTaskId(task.getId());
                file.setId(outputs.isEmpty() ? task.getId() : ids.nextId(IMAGE_TASK_ID_PREFIX));
                file.setOutputNo(outputs.size() + 1);
                long start = System.nanoTime();
                try {
                    storage.saveOutput(file, url, result.path("end_time").asText());
                    outputs.add(file);
                    events.publishEvent(ImageTaskProgressVO.receiving(task, outputs.size()));
                } catch (RestClientException | IllegalArgumentException e) {
                    log.warn("保存生图结果失败，taskId={}，序号={}，elapsedMs={}，error={}",
                            task.getId(), file.getOutputNo(), (System.nanoTime() - start) / 1_000_000,
                            ProviderFailure.describe(e));
                    fileService.deleteIfUnused(file);
                }
            }
            if (!outputs.isEmpty()) {
                int missing = task.getImageCount() - outputs.size();
                committed = settlement.finish(task, missing == 0 ? TASK_SUCCEEDED : TASK_PARTIAL, outputs,
                        missing == 0 ? null : "有 " + missing + " 张未生成");
            }
        } finally {
            if (!committed) {
                // 全部下载失败或事务回滚时，清理本次未入库的对象，释放租约等待重投。
                outputs.forEach(fileService::deleteIfUnused);
                mapper.releaseSettlementClaim(task.getId());
            }
        }
    }
}
