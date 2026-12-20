package com.aicreationcredits.client;

import com.aliyuncs.CommonRequest;
import com.aliyuncs.CommonResponse;
import com.aliyuncs.IAcsClient;
import com.aliyuncs.exceptions.ClientException;
import com.aliyuncs.http.MethodType;
import com.aliyuncs.http.ProtocolType;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.env.Environment;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class SmsCodeClientTest {
    private SmsCodeClient sender(String mode, String... profiles) {
        Environment env = mock(Environment.class);
        when(env.getActiveProfiles()).thenReturn(profiles);
        return new SmsCodeClient(env, new ObjectMapper(), mode, "", "", "示例签名", "SMS_0");
    }

    @Test
    void productionNeverFallsBackToLocalCodes() {
        assertFalse(sender("disabled", "dev").isConfigured());
        assertFalse(sender("aliyun", "prod").isConfigured());
        assertFalse(sender("local", "prod").isConfigured());
        assertFalse(sender("local", "dev", "prod").isConfigured());
        assertFalse(sender("local").isConfigured());
        assertTrue(sender("local", "local").isConfigured());
    }

    @Test
    void postsCodeInHttpsBodyAndRequiresProviderAcceptance() throws Exception {
        SmsCodeClient sms = sender("aliyun", "prod");
        IAcsClient client = mock(IAcsClient.class);
        ReflectionTestUtils.setField(sms, "client", client);
        CommonResponse reply = new CommonResponse();
        reply.setHttpStatus(200);
        reply.setData("{\"Code\":\"OK\"}");
        when(client.getCommonResponse(any())).thenReturn(reply, reply).thenThrow(new ClientException("timeout"));

        String phone = "13800000001";
        assertTrue(sms.send(phone, "000001"));
        ArgumentCaptor<CommonRequest> argument = ArgumentCaptor.forClass(CommonRequest.class);
        verify(client).getCommonResponse(argument.capture());
        CommonRequest request = argument.getValue();
        assertEquals(ProtocolType.HTTPS, request.getSysProtocol());
        assertEquals(MethodType.POST, request.getSysMethod());
        assertEquals("SendSms", request.getSysAction());
        assertEquals(Map.of("PhoneNumbers", phone, "TemplateParam", "{\"code\":\"000001\"}",
                "SignName", "示例签名", "TemplateCode", "SMS_0"), request.getSysBodyParameters());

        reply.setData("{\"Code\":\"isv.BUSINESS_LIMIT_CONTROL\"}");
        assertFalse(sms.send(phone, "000002"));
        assertFalse(sms.send(phone, "000003"));
        verify(client, times(3)).getCommonResponse(any());
    }
}
