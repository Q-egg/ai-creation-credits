package com.aicreationcredits.client;

import org.apache.http.conn.ConnectTimeoutException;
import org.apache.http.conn.ConnectionPoolTimeoutException;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.net.SocketTimeoutException;

/** 只保留可诊断的错误类型和状态码，原始异常可能含请求正文、签名 URL 或响应内容。 */
public final class ProviderFailure extends RestClientException {
    // 仅用本地定义的错误说明，不能传入供应商返回的文本。
    ProviderFailure(String reason) {
        super(reason);
    }

    public static boolean isRequestTimeout(Throwable error) {
        if (error instanceof RestClientResponseException) {
            int status = ((RestClientResponseException) error).getRawStatusCode();
            return status == 408 || status == 504;
        }
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            // 本地连接池已满时直接降级，避免重试加剧拥塞。
            if (cause instanceof ConnectionPoolTimeoutException) return false;
            if (cause instanceof SocketTimeoutException || cause instanceof ConnectTimeoutException) return true;
        }
        return false;
    }

    public static String describe(Throwable error) {
        if (error instanceof ProviderFailure) return "ProviderFailure " + error.getMessage();
        if (error instanceof RestClientResponseException) {
            return error.getClass().getSimpleName() + " HTTP " + ((RestClientResponseException) error).getRawStatusCode();
        }
        return NestedExceptionUtils.getMostSpecificCause(error).getClass().getSimpleName();
    }
}
