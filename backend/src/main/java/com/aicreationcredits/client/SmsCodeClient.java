package com.aicreationcredits.client;

import com.aliyuncs.CommonRequest;
import com.aliyuncs.CommonResponse;
import com.aliyuncs.DefaultAcsClient;
import com.aliyuncs.IAcsClient;
import com.aliyuncs.exceptions.ClientException;
import com.aliyuncs.http.FormatType;
import com.aliyuncs.http.MethodType;
import com.aliyuncs.http.ProtocolType;
import com.aliyuncs.policy.retry.RetryPolicy;
import com.aliyuncs.profile.DefaultProfile;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.annotation.PreDestroy;
import java.util.Map;

@Slf4j
@Component
public class SmsCodeClient {
    private final boolean local;
    private final IAcsClient client;
    private final String signName;
    private final String templateCode;
    private final ObjectMapper json;

    public SmsCodeClient(Environment environment, ObjectMapper json,
                         @Value("${ai-creation-credits.sms.mode:disabled}") String mode,
                         @Value("${ai-creation-credits.sms.access-key-id:}") String keyId,
                         @Value("${ai-creation-credits.sms.access-key-secret:}") String secret,
                         @Value("${ai-creation-credits.sms.sign-name:}") String signName,
                         @Value("${ai-creation-credits.sms.template-code:}") String templateCode) {
        String[] profiles = environment.getActiveProfiles();
        this.local = "local".equals(mode) && profiles.length == 1
                && ("local".equals(profiles[0]) || "dev".equals(profiles[0]));
        this.json = json;
        this.signName = signName;
        this.templateCode = templateCode;
        boolean configured = "aliyun".equals(mode) && StringUtils.hasText(keyId) && StringUtils.hasText(secret)
                && StringUtils.hasText(signName) && StringUtils.hasText(templateCode);
        client = configured ? new DefaultAcsClient(DefaultProfile.getProfile("cn-hangzhou", keyId, secret)) : null;
    }

    public boolean isConfigured() {
        return local || client != null;
    }

    public boolean send(String phone, String code) {
        if (local) {
            log.info("发送验证码成功，验证码为：{}", code);
            return true;
        }
        if (client == null) return false;

        CommonRequest request = new CommonRequest();
        request.setSysProtocol(ProtocolType.HTTPS);
        request.setSysMethod(MethodType.POST);
        request.setSysDomain("dysmsapi.aliyuncs.com");
        request.setSysVersion("2017-05-25");
        request.setSysAction("SendSms");
        request.setSysAccept(FormatType.JSON);
        request.setSysRetryPolicy(RetryPolicy.none());
        request.setSysConnectTimeout(3000);
        request.setSysReadTimeout(5000);
        request.putBodyParameter("PhoneNumbers", phone);
        request.putBodyParameter("SignName", signName);
        request.putBodyParameter("TemplateCode", templateCode);
        try {
            request.putBodyParameter("TemplateParam", json.writeValueAsString(Map.of("code", code)));
            CommonResponse response = client.getCommonResponse(request);
            return response.getHttpStatus() == 200 && "OK".equals(json.readTree(response.getData()).path("Code").asText());
        } catch (ClientException | JsonProcessingException | RuntimeException e) {
            // SDK 异常可能包含手机号、验证码或签名请求，不记录异常正文。
            log.warn("短信服务请求失败，异常类型 {}", e.getClass().getSimpleName());
            return false;
        }
    }

    @PreDestroy
    public void close() {
        if (client != null) client.shutdown();
    }
}
