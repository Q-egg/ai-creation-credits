package com.aicreationcredits.service;

import com.aicreationcredits.client.PromptRewriteClient;
import com.aicreationcredits.config.PromptRewriteProperties;
import org.apache.http.conn.ConnectionPoolTimeoutException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import java.net.SocketTimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PromptOptimizerTest {

    private final PromptRewriteClient client = mock(PromptRewriteClient.class);
    private PromptRewriteProperties properties;
    private PromptOptimizer optimizer;

    @BeforeEach
    void setUp() {
        properties = new PromptRewriteProperties();
        properties.setBaseUrl("https://example.test/v1");
        properties.setApiKey("test-key");
        properties.setModel("test-model");
        ModelCalls calls = mock(ModelCalls.class);
        when(calls.text(org.mockito.ArgumentMatchers.eq("rewrite"), org.mockito.ArgumentMatchers.eq(7L),
                org.mockito.ArgumentMatchers.eq(123L), org.mockito.ArgumentMatchers.any()))
                .thenAnswer(call -> call.getArgument(3, java.util.function.Supplier.class).get());
        optimizer = new PromptOptimizer(properties, client, calls);
    }

    @Test
    void stripsCodeFenceAndLabel() {
        when(client.rewritePrompt("女孩在湖边"))
                .thenReturn("```\n改写后的提示词：一位少女伫立在暮色笼罩的盐湖边缘。\n```");

        assertEquals("一位少女伫立在暮色笼罩的盐湖边缘。", optimizer.optimize(7L, 123L, "女孩在湖边"));
    }

    @Test
    void collapsesWhitespace() {
        when(client.rewritePrompt(anyString())).thenReturn("  湖面   倒映  晚霞 ");

        assertEquals("湖面 倒映 晚霞", optimizer.optimize(7L, 123L, "女孩在湖边"));
    }

    @Test
    void returnsNullOnBlankResult() {
        when(client.rewritePrompt(anyString())).thenReturn("   ");

        assertNull(optimizer.optimize(7L, 123L, "女孩在湖边"));
    }

    @Test
    void returnsNullOnRefusal() {
        when(client.rewritePrompt(anyString())).thenReturn("抱歉，我无法完成该请求。");

        assertNull(optimizer.optimize(7L, 123L, "女孩在湖边"));
    }

    @Test
    void returnsNullWithoutThrowingWhenClientFails() {
        when(client.rewritePrompt(anyString())).thenThrow(new RestClientException("timeout"));

        assertNull(optimizer.optimize(7L, 123L, "女孩在湖边"));
    }

    @Test
    void retriesTimedOutRewriteOnceAndUsesSecondResponse() {
        when(client.rewritePrompt("原文"))
                .thenThrow(new ResourceAccessException("timeout", new SocketTimeoutException()))
                .thenReturn("改写后的提示词：有薄雾的湖面");
        assertEquals("有薄雾的湖面", optimizer.optimize(7L, 123L, "原文"));
        verify(client, times(2)).rewritePrompt("原文");
    }

    @Test
    void fallsBackAfterSecondTimeout() {
        when(client.rewritePrompt("原文")).thenThrow(new HttpServerErrorException(HttpStatus.GATEWAY_TIMEOUT));
        assertNull(optimizer.optimize(7L, 123L, "原文"));
        verify(client, times(2)).rewritePrompt("原文");
    }

    @Test
    void doesNotRetryRateLimit() {
        when(client.rewritePrompt("原文")).thenThrow(new HttpClientErrorException(HttpStatus.TOO_MANY_REQUESTS));
        assertNull(optimizer.optimize(7L, 123L, "原文"));
        verify(client).rewritePrompt("原文");
    }

    @Test
    void exhaustedConnectionPoolFallsBackWithoutRetry() {
        when(client.rewritePrompt("原文")).thenThrow(
                new ResourceAccessException("pool exhausted", new ConnectionPoolTimeoutException()));
        assertNull(optimizer.optimize(7L, 123L, "原文"));
        verify(client).rewritePrompt("原文");
    }

    @Test
    void skipsClientWhenDisabled() {
        properties.setEnabled(false);

        assertNull(optimizer.optimize(7L, 123L, "女孩在湖边"));
        verify(client, never()).rewritePrompt(anyString());
    }

    @Test
    void skipsClientWhenNotConfigured() {
        properties.setApiKey("");

        assertNull(optimizer.optimize(7L, 123L, "女孩在湖边"));
        verify(client, never()).rewritePrompt(anyString());
    }

    @Test
    void truncatesOverlongResultByCodePoint() {
        properties.setMaxOutputChars(5);
        when(client.rewritePrompt(anyString())).thenReturn("一二三四五六七八");

        assertEquals("一二三四五", optimizer.optimize(7L, 123L, "女孩在湖边"));
    }

    @Test
    void returnsNullForBlankInput() {
        assertNull(optimizer.optimize(7L, 123L, "  "));
        verify(client, never()).rewritePrompt(anyString());
    }
}
