package com.aicreationcredits.client;

import com.aliyun.oss.ClientBuilderConfiguration;
import com.aliyun.oss.ClientException;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.common.auth.DefaultCredentialProvider;
import com.aliyun.oss.common.comm.SignVersion;
import com.aliyun.oss.model.LifecycleRule;
import com.aliyun.oss.model.ObjectMetadata;
import com.aliyun.oss.model.OSSObject;
import com.aliyun.oss.model.SetBucketLifecycleRequest;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.utils.ImageFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import javax.annotation.PreDestroy;
import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.Date;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.aicreationcredits.constants.ImageTaskConstants.IMAGE_ZONE;

@Slf4j
@Component
public class ImageTaskStorage {
    private static final DateTimeFormatter DATE_FOLDER = DateTimeFormatter.ofPattern("uuuu-M-d", Locale.ROOT);
    private static final Pattern OBJECT_KEY = Pattern.compile(
            "(?:image|reference)/[0-9]{4}-[0-9]{1,2}-[0-9]{1,2}/([0-9]+)\\.(png|jpg|jpeg|webp)");
    private static final Pattern GALLERY = Pattern.compile("gallery/(?:spring|redesign|recent-templates|community)/[a-z0-9-]+\\.webp");
    private static final String IMAGE_PREFIX = "image/";
    private static final String RETENTION_RULE_ID = "ai-image-retention";
    private final QwenImageClient client;
    private final String bucket;
    private final int retentionDays;
    private final OSS oss;

    @Autowired
    public ImageTaskStorage(ImageGenerationProperties properties, QwenImageClient client) {
        this(properties, client, createClient(properties.getOss()));
        applyRetentionPolicy();
    }

    ImageTaskStorage(ImageGenerationProperties properties, QwenImageClient client, OSS oss) {
        this.client = client;
        this.bucket = properties.getOss().getBucket();
        this.retentionDays = properties.getOss().getRetentionDays();
        this.oss = oss;
    }

    public void saveOutput(ImageFile file, String imageUrl, String completedAt) {
        byte[] image = client.download(imageUrl);
        String format = ImageFormat.read(new ByteArrayInputStream(image));
        if (format == null) {
            throw new RestClientException("生图结果不是有效图片");
        }
        save(file, image, format, imageDate(completedAt));
    }

    public void save(ImageFile file, byte[] image, String format, LocalDate date) {
        String prefix = file.getTaskId() == null ? "reference/" : IMAGE_PREFIX;
        String extension = "jpeg".equals(format) ? "jpg" : format;
        String key = prefix + date.format(DATE_FOLDER) + "/" + file.getId() + "." + extension;
        file.setObjectKey(key);
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentType("image/" + format);
        metadata.setContentLength(image.length);
        try {
            requireOss().putObject(bucket, key, new ByteArrayInputStream(image), metadata);
        } catch (OSSException | ClientException e) {
            throw new RestClientException("图片上传 OSS 失败", e);
        }
    }

    public String sign(ImageFile file, Date expiresAt) {
        if (!validKey(file)) {
            throw new RestClientException("参考图不可用");
        }
        try {
            return requireOss().generatePresignedUrl(bucket, file.getObjectKey(), expiresAt).toString();
        } catch (OSSException | ClientException e) {
            throw new RestClientException("生成参考图签名失败", e);
        }
    }

    /**
     * 读取图片并携带对象元数据，供查看/下载接口给出 Content-Length 与准确的 Content-Type。
     * 对象不存在（含过期清理）时返回 null。
     */
    public StoredImage readWithMetadata(ImageFile file) {
        if (isGalleryImage(file)) {
            ClassPathResource resource = new ClassPathResource(file.getObjectKey());
            if (!resource.exists()) return null;
            try {
                return new StoredImage(resource, resource.contentLength(), "image/webp");
            } catch (IOException e) {
                throw new RestClientException("内置作品读取失败", e);
            }
        }
        if (!validKey(file)) {
            return null;
        }
        try {
            OSSObject object = requireOss().getObject(bucket, file.getObjectKey());
            ObjectMetadata metadata = object.getObjectMetadata();
            return new StoredImage(new InputStreamResource(object.getObjectContent()),
                    metadata.getContentLength(), metadata.getContentType());
        } catch (OSSException e) {
            if ("NoSuchKey".equals(e.getErrorCode())) {
                return null;
            }
            throw new RestClientException("OSS 图片读取失败", e);
        } catch (ClientException e) {
            throw new RestClientException("OSS 图片读取失败", e);
        }
    }

    private static boolean isGalleryImage(ImageFile file) {
        return file.getObjectKey() != null && GALLERY.matcher(file.getObjectKey()).matches();
    }

    public boolean delete(ImageFile file) {
        // 彻底删除只清除个人引用，不删除多个用户共享的静态素材。
        if (isGalleryImage(file)) return true;
        if (oss == null || !validKey(file)) {
            return false;
        }
        try {
            oss.deleteObject(bucket, file.getObjectKey());
            return true;
        } catch (OSSException | ClientException e) {
            log.warn("OSS 图片清理失败，fileId={}", file.getId(), e);
            return false;
        }
    }

    /**
     * retentionDays>0 时以 OSS 生命周期规则清理 image/ 前缀到期对象；只维护本应用规则，保留桶上其他规则。
     * 应用失败不阻断启动。
     */
    public void applyRetentionPolicy() {
        if (oss == null || retentionDays <= 0) {
            return;
        }
        try {
            List<LifecycleRule> existing;
            try {
                existing = oss.getBucketLifecycle(bucket);
            } catch (OSSException e) {
                if (!"NoSuchLifecycle".equals(e.getErrorCode())) {
                    throw e;
                }
                existing = Collections.emptyList();
            }
            if (existing == null) {
                existing = Collections.emptyList();
            }
            List<LifecycleRule> kept = new ArrayList<>();
            for (LifecycleRule rule : existing) {
                if (RETENTION_RULE_ID.equals(rule.getId())) {
                    if (rule.getExpirationDays() == retentionDays && IMAGE_PREFIX.equals(rule.getPrefix())
                            && LifecycleRule.RuleStatus.Enabled == rule.getStatus()) {
                        return;
                    }
                } else {
                    kept.add(rule);
                }
            }
            kept.add(new LifecycleRule(RETENTION_RULE_ID, IMAGE_PREFIX,
                    LifecycleRule.RuleStatus.Enabled, retentionDays));
            SetBucketLifecycleRequest request = new SetBucketLifecycleRequest(bucket);
            request.setLifecycleRules(kept);
            oss.setBucketLifecycle(request);
            log.info("已应用 OSS 图片保留期规则，bucket={}, retentionDays={}", bucket, retentionDays);
        } catch (OSSException | ClientException e) {
            log.warn("应用 OSS 图片保留期策略失败，bucket={}, retentionDays={}", bucket, retentionDays, e);
        }
    }

    /**
     * 图片流及其对象元数据。
     */
    public static final class StoredImage {
        private final Resource resource;
        private final long contentLength;
        private final String contentType;

        public StoredImage(Resource resource, long contentLength, String contentType) {
            this.resource = resource;
            this.contentLength = contentLength;
            this.contentType = contentType;
        }

        public Resource getResource() {
            return resource;
        }

        public long getContentLength() {
            return contentLength;
        }

        public String getContentType() {
            return contentType;
        }
    }

    public static boolean validKey(ImageFile file) {
        String reference = file.getObjectKey();
        if (reference == null) {
            return false;
        }
        Matcher matcher = OBJECT_KEY.matcher(reference);
        return matcher.matches() && matcher.group(1).equals(String.valueOf(file.getId()));
    }

    private LocalDate imageDate(String completedAt) {
        if (completedAt != null && completedAt.length() >= 10) {
            try {
                return LocalDate.parse(completedAt.substring(0, 10));
            } catch (DateTimeParseException ignored) {
                // 兼容没有返回标准完成时间的任务。
            }
        }
        return LocalDate.now(IMAGE_ZONE);
    }

    private OSS requireOss() {
        if (oss == null) {
            throw new RestClientException("生图 OSS 存储尚未配置");
        }
        return oss;
    }

    private static OSS createClient(ImageGenerationProperties.Oss settings) {
        if (!settings.isConfigured()) {
            return null;
        }
        ClientBuilderConfiguration configuration = new ClientBuilderConfiguration();
        configuration.setSignatureVersion(SignVersion.V4);
        configuration.setConnectionTimeout(5000);
        configuration.setSocketTimeout(20000);
        return OSSClientBuilder.create()
                .endpoint(settings.getEndpoint())
                .region(settings.getRegion())
                .credentialsProvider(new DefaultCredentialProvider(settings.getAccessKeyId(), settings.getAccessKeySecret()))
                .clientConfiguration(configuration)
                .build();
    }

    @PreDestroy
    void close() {
        if (oss != null) {
            oss.shutdown();
        }
    }
}
