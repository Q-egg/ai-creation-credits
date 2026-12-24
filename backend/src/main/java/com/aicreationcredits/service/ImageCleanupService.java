package com.aicreationcredits.service;

import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.entity.ImageCleanup;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.mapper.ImageCleanupMapper;
import com.aicreationcredits.mapper.ImageFileMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Slf4j
@Service
@RequiredArgsConstructor
public class ImageCleanupService {
    private final ImageFileMapper files;
    private final ImageCleanupMapper cleanup;
    private final ImageTaskStorage storage;
    private final ImageGenerationProperties properties;
    private final TransactionTemplate transactions;

    // 清理意向与本地引用的移除一起提交。远端操作只在宽限期后执行，不占用数据库事务。
    @Scheduled(fixedDelay = 60000)
    public void collect() {
        for (ImageFile file : files.findPurges()) {
            transactions.executeWithoutResult(status -> {
                if (files.finishPurge(file.getId()) == 1) enqueue(file);
            });
        }
        for (Long id : files.findExpired()) {
            transactions.executeWithoutResult(status -> {
                ImageFile file = files.lockExpired(id);
                if (file != null && files.deleteById(id) == 1) enqueue(file);
            });
        }
    }

    private void enqueue(ImageFile file) {
        if (ImageTaskStorage.validKey(file) && !cleanup.referenced(file.getObjectKey())) {
            cleanup.enqueue(properties.getOss().getBucket(), file.getObjectKey(), null, null, null);
        }
    }

    @Scheduled(initialDelay = 60000, fixedDelay = 86400000)
    public void scan() {
        ImageGenerationProperties.Oss oss = properties.getOss();
        if (!oss.isConfigured() || !oss.isScanOrphans()) return;
        storage.inventory((key, etag) -> {
            if (!cleanup.referenced(key)) cleanup.enqueue(oss.getBucket(), key, null, null, etag);
        });
    }

    @Scheduled(fixedDelay = 60000)
    public void removeDue() {
        ImageGenerationProperties.Oss oss = properties.getOss();
        if (!oss.isConfigured()) return;
        for (ImageCleanup item : cleanup.due(oss.getBucket())) {
            if (cleanup.claim(item) == 0) continue;
            try {
                if ((item.getEtag() == null || oss.isScanOrphans()) && storage.matches(item)
                        && !cleanup.referenced(item.getObjectKey())) {
                    storage.delete(item.getObjectKey());
                }
                cleanup.discard(item);
            } catch (RuntimeException e) {
                log.warn("图片清理未完成，等待重试，id={}，error={}", item.getId(), e.getClass().getSimpleName());
            }
        }
    }
}
