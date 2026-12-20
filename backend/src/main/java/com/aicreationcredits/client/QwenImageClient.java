package com.aicreationcredits.client;

import com.aicreationcredits.config.ImageGenerationProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.List;
import java.util.Locale;

@Component
public class QwenImageClient {
    private static final long MAX_IMAGE_BYTES = 24 * 1024 * 1024;
    private final ImageGenerationProperties properties;
    private final ObjectMapper objectMapper;
    private final RestTemplate http;

    public QwenImageClient(ImageGenerationProperties properties, ObjectMapper objectMapper,
                           ProviderRequestFactory factory) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.http = factory.create(5, 20);
    }

    public String submit(String modelName, String prompt, int count, String size, List<String> references) {
        ObjectNode payload = objectMapper.createObjectNode();
        payload.put("model", modelName);
        ObjectNode message = payload.putObject("input").putArray("messages").addObject();
        message.put("role", "user");
        ArrayNode content = message.putArray("content");
        references.forEach(url -> content.addObject().put("image", url));
        content.addObject().put("text", prompt);
        payload.putObject("parameters").put("n", count).put("size", size);

        HttpHeaders headers = authorization();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("X-DashScope-Async", "enable");
        JsonNode response;
        try {
            response = http.postForObject(properties.getBaseUrl() + "/services/aigc/image-generation/generation",
                    new HttpEntity<>(payload, headers), JsonNode.class);
        } catch (HttpClientErrorException e) {
            if (e.getRawStatusCode() == 408) {
                throw e;
            }
            JsonNode error = readError(e.getResponseBodyAsByteArray());
            throw new SubmissionRejectedException(e.getRawStatusCode(),
                    errorField(error, "code"), errorField(error, "request_id"));
        }
        String taskId = response == null ? "" : response.at("/output/task_id").textValue();
        if (!StringUtils.hasText(taskId) || taskId.length() > 128) {
            throw new ProviderFailure("百炼未返回有效任务 ID");
        }
        return taskId;
    }

    public JsonNode query(String taskId) {
        JsonNode response = http.exchange(properties.getBaseUrl() + "/tasks/{taskId}", HttpMethod.GET,
                new HttpEntity<>(authorization()), JsonNode.class, taskId).getBody();
        if (response == null || !StringUtils.hasText(response.at("/output/task_status").textValue())) {
            throw new ProviderFailure("百炼未返回有效任务状态");
        }
        return response.path("output");
    }

    public byte[] download(String imageUrl) {
        URI uri = URI.create(imageUrl);
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase(Locale.ROOT);
        if (!"https".equalsIgnoreCase(uri.getScheme()) || uri.getRawUserInfo() != null
                || (uri.getPort() != -1 && uri.getPort() != 443)
                || !host.matches("dashscope-[a-z0-9-]+\\.oss-[a-z0-9-]+\\.aliyuncs\\.com")) {
            throw new ProviderFailure("百炼图片地址无效");
        }
        return http.execute(uri, HttpMethod.GET, null, response -> {
            MediaType contentType = response.getHeaders().getContentType();
            if (!response.getStatusCode().is2xxSuccessful()
                    || (contentType != null && !MediaType.IMAGE_PNG.isCompatibleWith(contentType)
                    && !MediaType.IMAGE_JPEG.isCompatibleWith(contentType)
                    && !MediaType.APPLICATION_OCTET_STREAM.isCompatibleWith(contentType))) {
                throw new ProviderFailure("百炼未返回支持的图片格式");
            }
            if (response.getHeaders().getContentLength() > MAX_IMAGE_BYTES) {
                throw new ProviderFailure("生图结果超过大小限制");
            }
            try (InputStream input = response.getBody(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                long total = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_IMAGE_BYTES) {
                        throw new ProviderFailure("生图结果超过大小限制");
                    }
                    output.write(buffer, 0, count);
                }
                if (total == 0) {
                    throw new ProviderFailure("生图结果为空");
                }
                return output.toByteArray();
            }
        });
    }

    private HttpHeaders authorization() {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(properties.getApiKey());
        return headers;
    }

    private JsonNode readError(byte[] body) {
        try {
            JsonNode error = objectMapper.readTree(body);
            return error == null ? objectMapper.createObjectNode() : error;
        } catch (IOException e) {
            return objectMapper.createObjectNode();
        }
    }

    private String errorField(JsonNode error, String name) {
        String value = error.path(name).asText();
        return value.matches("[a-zA-Z0-9][a-zA-Z0-9._-]{0,95}") ? value : "";
    }

    public static class SubmissionRejectedException extends RestClientException {
        private final String code;
        private final int status;

        private SubmissionRejectedException(int status, String code, String requestId) {
            super("百炼拒绝了生图请求，HTTP " + status
                    + (code.isEmpty() ? "" : "，code=" + code)
                    + (requestId.isEmpty() ? "" : "，requestId=" + requestId));
            this.code = code;
            this.status = status;
        }

        public boolean isServiceFailure() {
            return status == 429 || status == 401 || status == 403;
        }

        public String failureReason() {
            switch (code) {
                case "BadRequest.IllegalEndpoint":
                    return "百炼接入地址无效";
                case "InvalidApiKey":
                    return "百炼 API Key 无效";
                case "AccessDenied":
                case "Endpoint.AccessDenied":
                    return "百炼 API Key 没有访问该工作空间或模型的权限";
                case "AllocationQuota.FreeTierOnly":
                    return "该模型的百炼免费额度已用尽或到期";
                default:
                    return code.isEmpty() ? "模型服务拒绝了生图请求" : "模型服务拒绝了生图请求（" + code + "）";
            }
        }
    }
}
