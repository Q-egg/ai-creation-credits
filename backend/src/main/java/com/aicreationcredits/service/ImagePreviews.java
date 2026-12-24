package com.aicreationcredits.service;

import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.utils.ImageFormat;
import com.aicreationcredits.vo.ImageDownloadVO;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.io.IOException;

/** 只缓存派生图。调用方必须先核对当前用户对资产或帖子的访问权限。 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ImagePreviews {
    private static final int THUMB = 560;
    private final ImageFileMapper files;
    private final ImageTaskStorage storage;
    private final Cache<String, byte[]> previews = Caffeine.newBuilder()
            .maximumWeight(64 * 1024 * 1024)
            .weigher((String key, byte[] bytes) -> bytes.length).build();

    public ImageDownloadVO preview(ImageFile file, boolean thumbnail) {
        return jpeg(thumbnail ? render(file, THUMB) : detail(file));
    }

    public byte[] detail(ImageFile file) {
        return render(file, 1440);
    }

    public static ImageDownloadVO jpeg(byte[] data) {
        return data == null ? null : new ImageDownloadVO(new ByteArrayResource(data), data.length, "image/jpeg", "preview.jpg");
    }

    private byte[] render(ImageFile file, int edge) {
        if (!ImageTaskStorage.isGalleryImage(file) && !ImageTaskStorage.validKey(file)) return null;
        return previews.get(file.getObjectKey() + "/" + edge, key -> {
            if (edge == THUMB) {
                byte[] saved = files.thumbnail(file.getObjectKey()).orElse(null);
                if (saved != null) return saved;
            }
            ImageTaskStorage.StoredImage source = storage.readWithMetadata(file);
            if (source == null) return null;
            try {
                return ImageFormat.preview(source.getResource().getInputStream(), edge);
            } catch (IOException e) {
                return null;
            }
        });
    }

    @Scheduled(fixedDelay = 60000)
    public void prune() {
        files.pruneThumbnails();
    }

    // 独立补齐新成品和历史素材。生成失败不影响交付，重试间隔内仍支持按需预览。
    @Scheduled(fixedDelay = 5000)
    public void prepare() {
        for (ImageFile file : files.missingThumbnails()) {
            String key = file.getObjectKey();
            if (files.claimThumbnail(key) == 0) continue;
            try {
                byte[] data = render(file, THUMB);
                if (data != null) files.saveThumbnail(key, data);
            } catch (RuntimeException e) {
                log.warn("缩略图生成失败，fileId={}", file.getId(), e);
            }
        }
    }
}
