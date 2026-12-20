package com.aicreationcredits.service;

import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.infra.RedisIdWorker;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.utils.ImageFormat;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.ImageDownloadVO;
import com.aicreationcredits.vo.ImageUploadVO;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;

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

    public Result<ImageUploadVO> upload(MultipartFile upload) {
        if (upload == null || upload.isEmpty()) {
            return Result.fail("请选择要上传的图片");
        }
        if (upload.getSize() > 10 * 1024 * 1024) {
            return Result.fail("单张图片不能超过 10 MB");
        }
        byte[] bytes;
        try {
            bytes = upload.getBytes();
        } catch (IOException e) {
            return Result.fail("图片读取失败，请更换文件");
        }
        String extension = StringUtils.getFilenameExtension(upload.getOriginalFilename());
        String format = ImageFormat.read(new ByteArrayInputStream(bytes));
        if (format == null || !format.equalsIgnoreCase("jpg".equalsIgnoreCase(extension) ? "jpeg" : extension)) {
            return Result.fail("仅支持有效的 JPG、JPEG、PNG、WebP 图片，请更换文件");
        }

        ImageFile file = new ImageFile();
        file.setId(ids.nextId(IMAGE_TASK_ID_PREFIX));
        file.setUserId(UserHolder.getUser().getId());
        file.setExpiresAt(LocalDateTime.now(ZoneOffset.UTC).plus(properties.getUploadTtl()).truncatedTo(ChronoUnit.MILLIS));
        try {
            storage.save(file, bytes, format, LocalDate.now(IMAGE_ZONE));
            if (mapper.insert(file) != 1) {
                throw new IllegalStateException("保存参考图失败");
            }
        } catch (RuntimeException e) {
            deleteIfUnused(file);
            throw e;
        }
        return Result.ok(new ImageUploadVO(file.getId().toString(), "/api/image-files/" + file.getId() + "/image",
                file.getExpiresAt().toInstant(ZoneOffset.UTC).toString()));
    }

    public enum Scope {
        REFERENCE, ASSET, TASK_FIRST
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
        return readStoredImage(file);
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

    // 上传成功但落库结果不明时，先核对已提交的文件，避免误删。
    public void deleteIfUnused(ImageFile file) {
        if (file.getObjectKey() != null && mapper.selectById(file.getId()) == null) {
            storage.delete(file);
        }
    }

    // 数据库标记与解除关联提交后再删对象，失败的文件下次继续清理。
    @Scheduled(fixedDelay = 5000)
    public void cleanPurged() {
        for (ImageFile file : mapper.findPurges()) {
            mapper.finishPurge(file.getId(), storage.delete(file));
        }
    }

    @Scheduled(fixedDelay = 60000)
    public void cleanExpired() {
        for (Long id : mapper.findExpired()) {
            transactions.executeWithoutResult(status -> {
                ImageFile file = mapper.lockExpired(id);
                if (file != null && storage.delete(file)) {
                    mapper.deleteById(id);
                }
            });
        }
    }
}
