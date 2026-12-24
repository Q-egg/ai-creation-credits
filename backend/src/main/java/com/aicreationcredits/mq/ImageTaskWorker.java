package com.aicreationcredits.mq;

import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.config.TrafficProtection;
import com.aicreationcredits.infra.TrafficGate;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.service.ImageTransferService;
import com.aicreationcredits.service.PromptOptimizer;
import com.aicreationcredits.service.ModelCalls;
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
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import static com.aicreationcredits.constants.ImageTaskConstants.*;
import static com.aicreationcredits.constants.MqConstants.IMAGE_TASK_QUEUE;

@Slf4j
@Component
@RequiredArgsConstructor
public class ImageTaskWorker {
    private final ImageTaskMapper mapper;
    private final ImageGenerationProperties properties;
    private final QwenImageClient client;
    private final ImageTaskStorage storage;
    private final ImageTaskSettlement settlement;
    private final PromptOptimizer promptOptimizer;
    private final ImageFileMapper files;
    private final TrafficProtection traffic;
    private final ApplicationEventPublisher events;
    private final ImageTransferService transfers;
    private final ImageTaskSchedule schedule;
    private final ImageTaskExecutors executors;
    private final ModelCalls modelCalls;

    @Scheduled(fixedDelayString = "${ai-creation-credits.image-generation.expiry-scan-interval-ms:5000}")
    public void expireTasks() {
        for (ImageTask task : mapper.findExpiredTasks(properties.getTimeoutSeconds())) {
            try {
                settlement.expire(task);
            } catch (RuntimeException e) {
                log.warn("生图任务超时结算失败，taskId={}", task.getId(), e);
            }
        }
    }

    @RabbitListener(queues = IMAGE_TASK_QUEUE, concurrency = "2")
    public void process(String message) {
        // 兼容升级前队列中只包含任务编号的消息。
        String[] token = message.split(":", 2);
        ImageTask task = mapper.selectById(Long.parseLong(token[0]));
        if (task == null || task.getFinishTime() != null
                || task.getWorkVersion() != (token.length == 1 ? 0L : Long.parseLong(token[1]))) return;
        executors.execute(task, () -> run(task));
    }

    private void run(ImageTask task) {
        if (task.getStatus() == TASK_SETTLING) {
            if (acquire(task)) transfers.receive(task, null);
            return;
        }
        if (!properties.isProviderConfigured()) return;
        TrafficGate gate = task.getProviderTaskId() == null ? traffic.getProvider() : traffic.getQueries();
        TrafficGate.Permit permit = gate.tryEnter();
        if (permit == null) return;
        boolean failed = false;
        try {
            if (!acquire(task)) return;
            if (task.getProviderTaskId() != null) {
                poll(task);
            } else if (task.getSubmittedAt() != null) {
                String receipt = schedule.receipt(task.getId());
                if (receipt == null) schedule.later(task, properties.getPollIntervalSeconds(), 0);
                else saveReceipt(task, receipt);
            } else {
                submit(task);
            }
        } catch (QwenImageClient.SubmissionRejectedException e) {
            failed = e.isServiceFailure();
            log.warn("{}，taskId={}", e.getMessage(), task.getId());
            settlement.finish(task, TASK_FAILED, List.of(), e.failureReason());
        } catch (RestClientException | IllegalArgumentException e) {
            failed = true;
            int failures = task.getPollFailures() + 1;
            schedule.later(task, schedule.backoff(failures), failures);
            log.warn("生图调用未完成，taskId={}，error={}", task.getId(), ProviderFailure.describe(e));
        } finally {
            permit.finish(failed);
        }
    }

    private boolean acquire(ImageTask task) {
        if (mapper.acquireWork(task, properties.getLeaseSeconds(), properties.getTimeoutSeconds()) == 0) return false;
        task.setWorkVersion(task.getWorkVersion() + 1);
        if (task.getStatus() == TASK_QUEUED) task.setStatus(TASK_RUNNING);
        return true;
    }

    private void submit(ImageTask task) {
        events.publishEvent(ImageTaskProgressVO.running(task));
        String model = resolveModel(task);
        if (model == null) return;
        String optimized = promptOptimizer.optimize(task.getUserId(), task.getId(), task.getPrompt());
        List<String> references = signReferences(task);
        if (references == null) return;
        task.setProviderModelName(model);
        boolean handled = modelCalls.submit(task, () -> {
            String id = client.submit(model, optimized == null ? task.getPrompt() : optimized,
                    task.getImageCount(), outputSize(task), references);
            schedule.remember(task.getId(), id);
            saveReceipt(task, id);
        });
        if (!handled) schedule.later(task, properties.getPollIntervalSeconds(), 0);
    }

    private void saveReceipt(ImageTask task, String id) {
        int interval = properties.getPollIntervalSeconds();
        modelCalls.accepted(task, id, interval);
        schedule.index(task.getId(), interval);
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
        JsonNode result = client.query(task.getProviderTaskId());
        switch (result.path("task_status").asText()) {
            case "SUCCEEDED":
                int returned = result.path("choices").findValuesAsText("image").size();
                if (returned == 0) {
                    settlement.finish(task, TASK_FAILED, List.of(), "模型未返回图片，冻结点数已退回");
                } else if (transfers.begin(task, returned)
                        && !executors.execute(task, () -> transfers.receive(task, result))) {
                    schedule.later(task, properties.getPollIntervalSeconds(), 0);
                }
                break;
            case "FAILED":
            case "CANCELED":
                settlement.finish(task, TASK_FAILED, List.of(), failureReason(task, result));
                break;
            default:
                schedule.later(task, properties.getPollIntervalSeconds(), 0);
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
}
