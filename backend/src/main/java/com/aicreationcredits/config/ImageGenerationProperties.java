package com.aicreationcredits.config;

import lombok.Data;
import lombok.Getter;
import lombok.Setter;
import org.springframework.util.StringUtils;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "ai-creation-credits.image-generation")
public class ImageGenerationProperties {

    private Duration uploadTtl;
    private String baseUrl;
    private String apiKey;
    private int timeoutSeconds = 300;
    private int pollIntervalSeconds = 10;
    private int recoverySeconds = 300;
    private int leaseSeconds = 90;
    private int maxPendingTasks = 500;
    private int stageQueueCapacity = 50;
    private int submitConcurrency = 2;
    private int queryConcurrency = 2;
    private int transferConcurrency = 2;
    private Oss oss = new Oss();
    private Map<String, Model> models = new LinkedHashMap<>();

    public boolean isProviderConfigured() {
        return StringUtils.hasText(baseUrl) && StringUtils.hasText(apiKey);
    }

    public Model resolveModel(String modelCode) {
        return models.get(currentCode(modelCode));
    }

    public static String currentCode(String modelCode) {
        switch (modelCode) {
            case "fast":
                return "mini";
            case "advanced":
                return "high";
            case "standard":
            case "general":
            case "realistic":
            case "illustration":
                return "normal";
            default:
                return modelCode;
        }
    }

    @Data
    public static class Model {
        private String modelName;
        private Integer costPoints;
    }

    @Getter
    @Setter
    public static class Oss {
        private String endpoint;
        private String region;
        private String bucket;
        private String accessKeyId;
        private String accessKeySecret;
        /**
         * 图片保留天数，默认 0 不启用过期；大于 0 时由 OSS 生命周期规则自动清理。
         */
        private int retentionDays = 0;
        // 仅在两个前缀由当前数据库独占时开启历史对象清查。
        private boolean scanOrphans;

        public boolean isConfigured() {
            return StringUtils.hasText(endpoint) && StringUtils.hasText(region) && StringUtils.hasText(bucket)
                    && StringUtils.hasText(accessKeyId) && StringUtils.hasText(accessKeySecret);
        }
    }
}
