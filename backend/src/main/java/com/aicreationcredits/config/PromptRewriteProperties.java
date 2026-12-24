package com.aicreationcredits.config;

import com.aicreationcredits.constants.PromptRewriteConstants;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "ai-creation-credits.prompt-rewrite")
public class PromptRewriteProperties {

    /** 总开关，false 时改写逻辑整体跳过，直接用原文生图。 */
    private boolean enabled = true;
    private String baseUrl = "https://dashscope.aliyuncs.com/compatible-mode/v1";
    private String apiKey;
    private String model = "deepseek-v4.1-flash-1017";
    /** 读超时上限。worker 消费并发只有 2，不要设置过大。 */
    private int timeoutSeconds = 8;
    private String scoreVersion = "1";
    /** 改写结果字符上限，超长截断，防止超出 prompt 列长度。 */
    private int maxOutputChars = 1000;
    /** 可选：覆盖默认系统提示词，留空则用 PromptRewriteConstants 里的模板。 */
    private String systemPrompt;

    public boolean isConfigured() {
        return StringUtils.hasText(baseUrl) && StringUtils.hasText(apiKey) && StringUtils.hasText(model);
    }

    public String systemPromptOrDefault() {
        return StringUtils.hasText(systemPrompt)
                ? systemPrompt : PromptRewriteConstants.DEFAULT_SYSTEM_PROMPT;
    }
}
