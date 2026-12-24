package com.aicreationcredits.service;

import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.infra.RedisIdWorker;
import com.aicreationcredits.mapper.ImageCleanupMapper;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.utils.ImageFormat;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.ImageDownloadVO;
import com.aicreationcredits.vo.ImageUploadVO;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static com.aicreationcredits.constants.ImageTaskConstants.FILE_DATE;
import static com.aicreationcredits.constants.ImageTaskConstants.IMAGE_ZONE;
import static com.aicreationcredits.constants.RedisConstants.IMAGE_TASK_ID_PREFIX;

@Service
@RequiredArgsConstructor
public class ImageFileService {
    private final ImageFileMapper mapper;
    private final ImageTaskStorage storage;
    private final ImageGenerationProperties properties;
    private final RedisIdWorker ids;
    private final TransactionTemplate transactions;
    private final ImagePreviews previews;
    private final ImageCleanupMapper cleanup;

    public Result<ImageUploadVO> upload(MultipartFile upload) {
        if (upload == null || upload.isEmpty()) {
            return Result.fail("请选择要上传的图片");
        }
        if (upload.getSize() > 10 * 1024 * 1024) {
            return Result.fail("单张图片不能超过 10 MB");
        }
        String format;
        try {
            format = ImageFormat.read(upload.getInputStream());
        } catch (IOException e) {
            return Result.fail("图片读取失败，请更换文件");
        }
        String extension = StringUtils.getFilenameExtension(upload.getOriginalFilename());
        if (format == null || !format.equalsIgnoreCase("jpg".equalsIgnoreCase(extension) ? "jpeg" : extension)) {
            return Result.fail("仅支持有效的 JPG、JPEG、PNG、WebP 图片，请更换文件");
        }

        ImageFile file = new ImageFile();
        file.setId(ids.nextId(IMAGE_TASK_ID_PREFIX));
        file.setUserId(UserHolder.getUser().getId());
        file.setExpiresAt(LocalDateTime.now(ZoneOffset.UTC).plus(properties.getUploadTtl()).truncatedTo(ChronoUnit.MILLIS));
        file.setObjectKey(ImageTaskStorage.referenceKey(file.getId(), format));
        // 在 PUT 之前登记唯一来源，响应丢失或进程中断后仍能回收本次写入。
        String source = UUID.randomUUID().toString();
        String bucket = properties.getOss().getBucket();
        cleanup.enqueue(bucket, file.getObjectKey(), source, null, null);
        try (InputStream input = upload.getInputStream()) {
            storage.saveReference(file, input, upload.getSize(), format, source);
        } catch (IOException e) {
            return Result.fail("图片读取失败，请更换文件");
        }
        transactions.executeWithoutResult(status -> {
            if (mapper.insert(file) != 1) throw new IllegalStateException("保存参考图失败");
            cleanup.cancelUpload(bucket, file.getObjectKey(), source);
        });
        return Result.ok(new ImageUploadVO(file.getId().toString(), "/api/image-files/" + file.getId() + "/image",
                file.getExpiresAt().toInstant(ZoneOffset.UTC).toString()));
    }

    public enum Scope {
        REFERENCE, ASSET, THUMBNAIL, TASK_FIRST
    }

    public ImageDownloadVO loadImage(long id, Scope scope) {
        List<ImageFile> files = mapper.findAvailable(UserHolder.getUser().getId(), List.of(id), false);
        if (files.isEmpty()) {
            return null;
        }
        ImageFile file = files.get(0);
        if (scope != Scope.REFERENCE && file.getTaskId() == null
                || scope == Scope.TASK_FIRST && !file.getId().equals(file.getTaskId())) {
            return null;
        }
        return scope == Scope.THUMBNAIL ? previews.preview(file, true) : readStoredImage(file);
    }

    public ImageDownloadVO readStoredImage(ImageFile file) {
        long id = file.getId();
        ImageTaskStorage.StoredImage image = storage.readWithMetadata(file);
        if (image == null) {
            return null;
        }
        String extension = StringUtils.getFilenameExtension(file.getObjectKey());
        String fileName = "ai-image-" + file.getCreateTime().toInstant(ZoneOffset.UTC)
                .atZone(IMAGE_ZONE).format(FILE_DATE) + "-" + id + "." + extension;
        String type = image.getContentType();
        if (!StringUtils.hasText(type) || !type.startsWith("image/")) {
            type = "image/" + ("jpg".equals(extension) ? "jpeg" : extension);
        }
        return new ImageDownloadVO(image.getResource(), image.getContentLength(), type, fileName);
    }
}
