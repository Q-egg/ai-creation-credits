package com.aicreationcredits.client;

import org.apache.http.config.RegistryBuilder;
import org.apache.http.config.SocketConfig;
import org.apache.http.conn.socket.ConnectionSocketFactory;
import org.apache.http.conn.socket.PlainConnectionSocketFactory;
import org.apache.http.conn.ssl.SSLConnectionSocketFactory;
import org.apache.http.impl.client.CloseableHttpClient;
import org.apache.http.impl.client.HttpClientBuilder;
import org.apache.http.impl.client.HttpClients;
import org.apache.http.impl.conn.PoolingHttpClientConnectionManager;
import org.apache.http.protocol.HttpContext;
import org.apache.http.ssl.SSLContexts;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.client.HttpComponentsClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestTemplate;

import javax.annotation.PreDestroy;
import java.io.Closeable;
import java.io.IOException;
import java.net.Proxy;
import java.net.Socket;

/** 仅供百炼的提示词、生图和结果下载使用，连接池随 Spring 容器关闭。 */
@Component
public final class ProviderRequestFactory implements Closeable {
    // 覆盖当前 24 个并发报价和 2 个生图消费者，避免默认的单域名 2 连接限制。
    private static final int MAX_CONNECTIONS = 32;
    private final CloseableHttpClient client;
    private final RestTemplateBuilder builder;

    public ProviderRequestFactory(RestTemplateBuilder builder,
                                  @Value("${ai-creation-credits.dashscope.use-proxy}") boolean useProxy) {
        this.builder = builder;
        // 带认证的请求不跟随重定向。重试策略由业务决定，尤其不能重放付费的生图提交。
        HttpClientBuilder http = HttpClients.custom().disableRedirectHandling()
                .disableAutomaticRetries().disableCookieManagement();
        if (useProxy) {
            // 代理的 CONNECT 握手在业务读取超时生效前发生，单独限制等待时间。
            http.useSystemProperties().setDefaultSocketConfig(SocketConfig.custom().setSoTimeout(5000).build())
                    .setMaxConnTotal(MAX_CONNECTIONS).setMaxConnPerRoute(MAX_CONNECTIONS);
        } else {
            http.setConnectionManager(directConnections());
        }
        this.client = http.build();
    }

    private static PoolingHttpClientConnectionManager directConnections() {
        // 只跳过 HTTP 代理时，JDK 仍可能为底层 TCP 连接选择 SOCKS 代理。
        // 先建立直连 Socket，再由 Apache 按系统信任库和默认主机名校验完成 TLS 握手。
        PlainConnectionSocketFactory plain = new PlainConnectionSocketFactory() {
            @Override
            public Socket createSocket(HttpContext context) {
                return new Socket(Proxy.NO_PROXY);
            }
        };
        SSLConnectionSocketFactory tls = new SSLConnectionSocketFactory(
                SSLContexts.createSystemDefault(), SSLConnectionSocketFactory.getDefaultHostnameVerifier()) {
            @Override
            public Socket createSocket(HttpContext context) {
                return new Socket(Proxy.NO_PROXY);
            }
        };
        PoolingHttpClientConnectionManager pool = new PoolingHttpClientConnectionManager(
                RegistryBuilder.<ConnectionSocketFactory>create()
                        .register("http", plain).register("https", tls).build());
        pool.setMaxTotal(MAX_CONNECTIONS);
        pool.setDefaultMaxPerRoute(MAX_CONNECTIONS);
        return pool;
    }

    RestTemplate create(int connectSeconds, int readSeconds) {
        return builder.requestFactory(() -> {
            HttpComponentsClientHttpRequestFactory factory = new HttpComponentsClientHttpRequestFactory(client);
            factory.setConnectionRequestTimeout(connectSeconds * 1000);
            factory.setConnectTimeout(connectSeconds * 1000);
            factory.setReadTimeout(readSeconds * 1000);
            return factory;
        }).build();
    }

    @Override
    @PreDestroy
    public void close() throws IOException {
        client.close();
    }
}
