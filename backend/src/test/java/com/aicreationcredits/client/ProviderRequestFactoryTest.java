package com.aicreationcredits.client;

import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.config.PromptRewriteProperties;
import com.aicreationcredits.service.PromptOptimizer;
import com.aicreationcredits.service.ModelCalls;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class ProviderRequestFactoryTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void bothClientsFollowYamlSettingOnRealConnections(boolean useProxy) throws Exception {
        ProxySelector original = ProxySelector.getDefault();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger proxyRequests = new AtomicInteger();
        server.createContext("/", exchange -> {
            // HTTP 代理收到绝对 URI，直连服务器收到相对路径。
            if (exchange.getRequestURI().isAbsolute()) proxyRequests.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            byte[] body = ("{\"choices\":[{\"message\":{\"content\":\"revised\"}}],"
                    + "\"output\":{\"task_id\":\"job-1\"}}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        ProxySelector selector = ProxySelector.of(server.getAddress());
        try (var context = new AnnotationConfigApplicationContext()) {
            ProxySelector.setDefault(selector);
            var yaml = new YamlPropertySourceLoader().load("app", new ClassPathResource("application.yml"));
            yaml.forEach(source -> context.getEnvironment().getPropertySources().addLast(source));
            TestPropertyValues.of("dev.dashscope.use-proxy=" + useProxy).applyTo(context);
            context.registerBean(RestTemplateBuilder.class, () -> new RestTemplateBuilder());
            context.register(ObjectMapper.class, ImageGenerationProperties.class, PromptRewriteProperties.class,
                    ProviderRequestFactory.class, QwenImageClient.class, PromptRewriteClient.class);
            context.refresh();

            String url = "http://127.0.0.1:" + server.getAddress().getPort();
            context.getBean(PromptRewriteProperties.class).setBaseUrl(url);
            context.getBean(PromptRewriteProperties.class).setApiKey("test-only");
            context.getBean(ImageGenerationProperties.class).setBaseUrl(url);
            context.getBean(ImageGenerationProperties.class).setApiKey("test-only");
            assertEquals("revised", context.getBean(PromptRewriteClient.class).rewritePrompt("湖面"));
            assertEquals("job-1", context.getBean(QwenImageClient.class)
                    .submit("model", "湖面", 1, "1024*1024", List.of()));
            assertEquals(useProxy ? 2 : 0, proxyRequests.get());
            assertSame(selector, ProxySelector.getDefault());
        } finally {
            ProxySelector.setDefault(original);
            server.stop(0);
        }
    }

    @Test
    void nullRewriteContentFallsBackWithoutSendingTheLiteralNull() throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger attempts = new AtomicInteger();
        server.createContext("/chat/completions", exchange -> {
            attempts.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            byte[] body = "{\"choices\":[{\"message\":{\"content\":null}}]}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try (var factory = new ProviderRequestFactory(new RestTemplateBuilder(), false)) {
            var options = new PromptRewriteProperties();
            options.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            options.setApiKey("test-only");
            var client = new PromptRewriteClient(options, new ObjectMapper(), factory);
            ModelCalls calls = org.mockito.Mockito.mock(ModelCalls.class);
            org.mockito.Mockito.when(calls.text(org.mockito.Mockito.eq("rewrite"), org.mockito.Mockito.eq(7L),
                    org.mockito.Mockito.eq(123L), org.mockito.Mockito.any()))
                    .thenAnswer(call -> call.getArgument(3, java.util.function.Supplier.class).get());
            assertNull(new PromptOptimizer(options, client, calls).optimize(7L, 123L, "湖面"));
            assertEquals(1, attempts.get());
        } finally {
            server.stop(0);
        }
    }

    @Test
    void directTlsNeverConsultsSystemSocksSelector() throws Exception {
        ProxySelector original = ProxySelector.getDefault();
        AtomicInteger socksLookups = new AtomicInteger();
        try (ServerSocket server = new ServerSocket();
             ProviderRequestFactory factory = new ProviderRequestFactory(new RestTemplateBuilder(), false)) {
            server.bind(new InetSocketAddress("127.0.0.1", 0));
            ProxySelector.setDefault(new ProxySelector() {
                @Override
                public List<Proxy> select(URI uri) {
                    if ("socket".equals(uri.getScheme())) socksLookups.incrementAndGet();
                    return List.of(Proxy.NO_PROXY);
                }

                @Override
                public void connectFailed(URI uri, SocketAddress address, IOException reason) {
                    fail(reason);
                }
            });
            // 只接收 TLS ClientHello 的首字节，不连接任何外部模型服务。
            var firstByte = CompletableFuture.supplyAsync(() -> {
                try (Socket socket = server.accept()) {
                    socket.setSoTimeout(2000);
                    return socket.getInputStream().read();
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            });
            var caller = factory.create(2, 2);
            assertThrows(ResourceAccessException.class,
                    () -> caller.headForHeaders("https://127.0.0.1:" + server.getLocalPort() + "/"));
            assertEquals(0x16, firstByte.get(3, TimeUnit.SECONDS));
            assertEquals(0, socksLookups.get());
        } finally {
            ProxySelector.setDefault(original);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void doesNotReplaySubmissionOnDisconnectOrRedirect(boolean redirect) throws Exception {
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger received = new AtomicInteger();
        server.createContext("/", exchange -> {
            exchange.getRequestBody().readAllBytes();
            if (received.incrementAndGet() == 1 && redirect) {
                exchange.getResponseHeaders().set("Location", "/other");
                exchange.sendResponseHeaders(307, -1);
            }
            exchange.close();
        });
        server.start();
        try (var factory = new ProviderRequestFactory(new RestTemplateBuilder(), false)) {
            ImageGenerationProperties options = new ImageGenerationProperties();
            options.setBaseUrl("http://127.0.0.1:" + server.getAddress().getPort());
            options.setApiKey("test-only");
            var client = new QwenImageClient(options, new ObjectMapper(), factory);
            assertThrows(RestClientException.class,
                    () -> client.submit("model", "湖面", 1, "1024*1024", List.of()));
            assertEquals(1, received.get());
        } finally {
            server.stop(0);
        }
    }
}
