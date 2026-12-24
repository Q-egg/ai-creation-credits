package com.aicreationcredits.client;

import cn.hutool.core.util.HexUtil;
import cn.hutool.crypto.digest.DigestAlgorithm;
import cn.hutool.crypto.digest.Digester;
import com.aliyun.oss.ClientBuilderConfiguration;
import com.aliyun.oss.ClientException;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSClientBuilder;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.common.auth.DefaultCredentialProvider;
import com.aliyun.oss.common.comm.SignVersion;
import com.aliyun.oss.model.LifecycleRule;
import com.aliyun.oss.model.ListObjectsV2Request;
import com.aliyun.oss.model.ListObjectsV2Result;
import com.aliyun.oss.model.ObjectMetadata;
import com.aliyun.oss.model.OSSObject;
import com.aliyun.oss.model.OSSObjectSummary;
import com.aliyun.oss.model.SetBucketLifecycleRequest;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.entity.ImageCleanup;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.entity.ImageTransfer;
import com.aicreationcredits.utils.ImageFormat;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;

import javax.annotation.PreDestroy;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.aicreationcredits.constants.ImageTaskConstants.IMAGE_ZONE;

@Slf4j
@Component
public class ImageTaskStorage {
    private static final DateTimeFormatter DATE_FOLDER = DateTimeFormatter.ofPattern("uuuu-M-d", Locale.ROOT);
    private static final Pattern OBJECT_KEY = Pattern.compile(
            "(?:image|reference)/[0-9]{4}-[0-9]{1,2}-[0-9]{1,2}/([0-9]{1,20})\\.(png|jpg|jpeg|webp)");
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

    // 下载与上传分开，业务层在 PUT 之前先持久化对象键与内容摘要。
    public void downloadOutput(ImageTransfer part, String url, String completedAt, Path target) throws IOException {
        MessageDigest digest = new Digester(DigestAlgorithm.SHA256).getDigest();
        try (DigestOutputStream output = new DigestOutputStream(Files.newOutputStream(target), digest)) {
            client.download(url, output);
        }
        String format = ImageFormat.read(Files.newInputStream(target));
        if (format == null) throw new RestClientException("生图结果不是有效图片");
        String hash = HexUtil.encodeHexStr(digest.digest());
        if (part.getContentHash() != null && !hash.equals(part.getContentHash())) {
            throw new RestClientException("重新查询的图片与原结果不符");
        }
        part.setContentHash(hash);
        if (part.getObjectKey() == null) {
            part.setObjectKey(key(IMAGE_PREFIX, imageDate(completedAt), part.getFileId(), format));
        }
    }

    private static String key(String prefix, LocalDate date, long id, String format) {
        return prefix + date.format(DATE_FOLDER) + "/" + id + "." + ("jpeg".equals(format) ? "jpg" : format);
    }

    public static String referenceKey(long id, String format) {
        return key("reference/", LocalDate.now(IMAGE_ZONE), id, format);
    }

    public void saveReference(ImageFile file, InputStream input, long length, String format, String source) {
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.addUserMetadata("source", source);
        put(file.getObjectKey(), input, length, format, metadata);
    }

    public void uploadOutput(ImageTransfer part, Path image) throws IOException {
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.addUserMetadata("sha256", part.getContentHash());
        metadata.addUserMetadata("source", part.source());
        String key = part.getObjectKey();
        String extension = key.substring(key.lastIndexOf('.') + 1);
        try (InputStream input = new FileInputStream(image.toFile())) {
            put(key, input, Files.size(image), "jpg".equals(extension) ? "jpeg" : extension, metadata);
        }
    }

    private void put(String key, InputStream image, long length, String format, ObjectMetadata metadata) {
        metadata.setHeader("x-oss-forbid-overwrite", "true");
        metadata.setContentType("image/" + format);
        metadata.setContentLength(length);
        try {
            requireOss().putObject(bucket, key, image, metadata);
        } catch (OSSException | ClientException e) {
            throw new RestClientException("图片上传 OSS 失败", e);
        }
    }

    // 只有明确不存在才能重新上传。无权限、超时或内容冲突都保留待核对状态。
    public boolean hasOutput(ImageTransfer part) {
        try {
            ObjectMetadata metadata = requireOss().getObjectMetadata(bucket, part.getObjectKey());
            if (part.getContentHash() == null || !matchesReceipt(metadata, part.source(), part.getContentHash())) {
                throw new RestClientException("OSS 对象与转存记录不符");
            }
            return true;
        } catch (OSSException e) {
            if ("NoSuchKey".equals(e.getErrorCode())) return false;
            throw new RestClientException("OSS 图片核对失败", e);
        } catch (ClientException e) {
            throw new RestClientException("OSS 图片核对失败", e);
        }
    }

    private static boolean matchesReceipt(ObjectMetadata metadata, String source, String hash) {
        return source.equals(userMetadata(metadata, "source"))
                && (hash == null || hash.equals(userMetadata(metadata, "sha256")));
    }

    // 代理改变 x-oss-meta- 前缀大小写时，SDK 可能把自定义头留在原始元数据中。
    private static Object userMetadata(ObjectMetadata metadata, String name) {
        String value = metadata.getUserMetadata().get(name);
        return value == null ? metadata.getRawMetadata().get("x-oss-meta-" + name) : value;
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

    public static boolean isGalleryImage(ImageFile file) {
        return file.getObjectKey() != null && GALLERY.matcher(file.getObjectKey()).matches();
    }

    public void inventory(BiConsumer<String, String> inspect) {
        for (String prefix : List.of(IMAGE_PREFIX, "reference/")) {
            ListObjectsV2Request request = new ListObjectsV2Request(bucket, prefix).withMaxKeys(200);
            ListObjectsV2Result page;
            do {
                page = requireOss().listObjectsV2(request);
                for (OSSObjectSummary item : page.getObjectSummaries()) {
                    if (OBJECT_KEY.matcher(item.getKey()).matches() && item.getETag() != null) {
                        inspect.accept(item.getKey(), item.getETag());
                    }
                }
                request.setContinuationToken(page.getNextContinuationToken());
            } while (page.isTruncated() && page.getNextContinuationToken() != null);
        }
    }

    // 只处理申请清理时已存在的那一版对象。缺失或已替换时丢弃旧申请。
    public boolean matches(ImageCleanup item) {
        if (!OBJECT_KEY.matcher(item.getObjectKey()).matches()) return false;
        try {
            ObjectMetadata meta = requireOss().getObjectMetadata(bucket, item.getObjectKey());
            // 上传意向先于 PUT 落库，来源标记比修改时间更准确。
            if (item.getSource() != null) {
                return matchesReceipt(meta, item.getSource(), item.getContentHash());
            }
            return meta.getLastModified() != null
                    && meta.getLastModified().toInstant().isBefore(item.getCreatedAt().toInstant(ZoneOffset.UTC))
                    && (item.getEtag() == null || item.getEtag().equals(meta.getETag()));
        } catch (OSSException e) {
            if ("NoSuchKey".equals(e.getErrorCode())) return false;
            throw e;
        }
    }

    public void delete(String key) {
        if (!OBJECT_KEY.matcher(key).matches()) throw new IllegalArgumentException("无效的清理对象键");
        requireOss().deleteObject(bucket, key);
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
        Long storageId = file.getStorageId();
        if (storageId != null && (!file.getId().equals(file.getTaskId())
                || !Integer.valueOf(1).equals(file.getOutputNo()) || !reference.startsWith(IMAGE_PREFIX))) {
            return false;
        }
        Matcher matcher = OBJECT_KEY.matcher(reference);
        return matcher.matches() && matcher.group(1).equals(String.valueOf(storageId == null ? file.getId() : storageId));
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
