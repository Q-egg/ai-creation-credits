package com.aicreationcredits.service;

import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.client.ProviderFailure;
import com.aicreationcredits.client.QwenImageClient;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.entity.ImageTransfer;
import com.aicreationcredits.infra.RedisIdWorker;
import com.aicreationcredits.mapper.ImageTaskMapper;
import com.aicreationcredits.mapper.ImageTransferMapper;
import com.aicreationcredits.mq.ImageTaskSchedule;
import com.aicreationcredits.vo.ImageTaskProgressVO;
import com.fasterxml.jackson.databind.JsonNode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static com.aicreationcredits.constants.ImageTaskConstants.TASK_SETTLING;
import static com.aicreationcredits.constants.RedisConstants.IMAGE_TASK_ID_PREFIX;
import static com.aicreationcredits.entity.ImageTransfer.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class ImageTransferService {
    private final ImageTaskMapper tasks;
    private final ImageTransferMapper transfers;
    private final ImageGenerationProperties properties;
    private final RedisIdWorker ids;
    private final ImageTaskStorage storage;
    private final QwenImageClient client;
    private final ImageTaskSchedule schedule;
    private final ImageTaskSettlement settlement;
    private final ApplicationEventPublisher events;

    @Transactional
    public boolean begin(ImageTask task, int returned) {
        int recovery = properties.getRecoverySeconds();
        if (tasks.startTransfer(task, properties.getTimeoutSeconds(), recovery) == 0) return false;
        for (int i = 1; i <= Math.min(returned, task.getImageCount()); i++) {
            ImageTransfer part = new ImageTransfer();
            part.setTaskId(task.getId());
            part.setSourceNo(i);
            part.setFileId(i == 1 ? task.getId() : ids.nextId(IMAGE_TASK_ID_PREFIX));
            transfers.insert(part);
        }
        task.setStatus(TASK_SETTLING);
        task.setRecoveryUntil(now().plusSeconds(recovery));
        return true;
    }

    // 首轮直接使用查询响应。发生重投时，只为尚需下载的图片重新查询临时地址。
    public void receive(ImageTask task, JsonNode result) {
        List<ImageTransfer> parts = transfers.list(task.getId());
        int saved = (int) parts.stream().filter(p -> p.getStatus() == SAVED).count();
        events.publishEvent(ImageTaskProgressVO.receiving(task, saved));
        LocalDateTime next = task.getRecoveryUntil();
        for (ImageTransfer part : parts) {
            if (part.getStatus() == SAVED) continue;
            if (!now().isBefore(task.getRecoveryUntil())) return;
            if (part.getNextRetryTime() != null && part.getNextRetryTime().isAfter(now())) {
                if (part.getNextRetryTime().isBefore(next)) next = part.getNextRetryTime();
                continue;
            }
            part.setAttempts(part.getAttempts() + 1);
            try {
                if (part.getStatus() != UPLOADING || !storage.hasOutput(part)) {
                    if (result == null) result = client.query(task.getProviderTaskId());
                    List<String> urls = result.path("choices").findValuesAsText("image");
                    if (Math.min(urls.size(), task.getImageCount()) != parts.size()) {
                        throw new RestClientException("原图顺序无法确认");
                    }
                    String url = urls.get(part.getSourceNo() - 1);
                    if (!transfer(task, part, url, result.path("end_time").asText())) return;
                }
                part.setStatus(SAVED);
                part.setFailureReason(null);
                part.setNextRetryTime(null);
            } catch (IOException | RestClientException | IllegalArgumentException e) {
                part.setFailureReason(ProviderFailure.describe(e));
                part.setNextRetryTime(now().plusSeconds(schedule.backoff(part.getAttempts())));
                if (part.getNextRetryTime().isBefore(next)) next = part.getNextRetryTime();
            }
            if (transfers.save(part, task.getWorkVersion()) == 0) return;
            if (part.getStatus() == SAVED) events.publishEvent(ImageTaskProgressVO.receiving(task, ++saved));
        }
        if (!parts.isEmpty() && saved == parts.size()) {
            settlement.complete(task, parts);
        } else {
            int delay = (int) Math.max(1, (Duration.between(now(), next).toMillis() + 999) / 1000);
            schedule.later(task, delay, 0);
        }
    }

    private boolean transfer(ImageTask task, ImageTransfer part, String url, String completedAt) throws IOException {
        Path image = Files.createTempFile("zx-transfer-", ".tmp");
        try {
            storage.downloadOutput(part, url, completedAt, image);
            part.setStatus(UPLOADING);
            if (transfers.save(part, task.getWorkVersion()) == 0) return false;
            storage.uploadOutput(part, image);
            return true;
        } finally {
            try {
                Files.deleteIfExists(image);
            } catch (IOException e) {
                log.warn("转存临时文件清理失败，taskId={}", task.getId(), e);
            }
        }
    }

    private static LocalDateTime now() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }
}
