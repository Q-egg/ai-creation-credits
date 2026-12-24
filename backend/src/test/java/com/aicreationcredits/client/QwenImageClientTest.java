package com.aicreationcredits.client;

import com.aicreationcredits.config.ImageGenerationProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

class QwenImageClientTest {
    private static final String BASE_URL = "https://example.test/api/v1";
    private MockRestServiceServer server;
    private QwenImageClient client;
    private ProviderRequestFactory factory;

    @BeforeEach
    void setUp() {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.setBaseUrl(BASE_URL);
        properties.setApiKey("test-key");
        AtomicReference<MockRestServiceServer> mockServer = new AtomicReference<>();
        RestTemplateBuilder builder = new RestTemplateBuilder()
                .additionalCustomizers(template -> mockServer.set(MockRestServiceServer.bindTo(template).build()));
        factory = new ProviderRequestFactory(builder, false);
        client = new QwenImageClient(properties, new ObjectMapper(), factory);
        server = mockServer.get();
    }

    @AfterEach
    void closePool() throws java.io.IOException {
        factory.close();
    }

    @Test
    void submitsSingleImageWithSelectedModelAndQueriesByProviderId() {
        server.expect(requestTo(BASE_URL + "/services/aigc/image-generation/generation"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer test-key"))
                .andExpect(header("X-DashScope-Async", "enable"))
                .andExpect(jsonPath("$.model").value("qwen-image-3.0-pro"))
                .andExpect(jsonPath("$.input.messages[0].content[0].text").value("月下的窗台"))
                .andExpect(jsonPath("$.parameters.n").value(1))
                .andRespond(withSuccess("{\"output\":{\"task_id\":\"provider-id\"}}", MediaType.APPLICATION_JSON));
        server.expect(requestTo(BASE_URL + "/tasks/provider-id"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer test-key"))
                .andRespond(withSuccess("{\"output\":{\"task_status\":\"SUCCEEDED\",\"choices\":["
                        + "{\"message\":{\"content\":[{\"image\":\"https://example.test/image.png\"}]}}]}}",
                        MediaType.APPLICATION_JSON));

        JsonNode output = client.query(client.submit("qwen-image-3.0-pro", "月下的窗台", 1, "1024*1024", java.util.List.of()));

        assertEquals("SUCCEEDED", output.path("task_status").asText());
        assertEquals("https://example.test/image.png", output.at("/choices/0/message/content/0/image").asText());
        server.verify();
    }

    @Test
    void submitsOrderedReferencesWithCountAndResolution() {
        server.expect(requestTo(BASE_URL + "/services/aigc/image-generation/generation"))
                .andExpect(jsonPath("$.input.messages[0].content[0].image").value("https://example.test/second"))
                .andExpect(jsonPath("$.input.messages[0].content[1].image").value("https://example.test/first"))
                .andExpect(jsonPath("$.input.messages[0].content[2].text").value("组合两图"))
                .andExpect(jsonPath("$.parameters.n").value(4))
                .andExpect(jsonPath("$.parameters.size").value("2560*1440"))
                .andRespond(withSuccess("{\"output\":{\"task_id\":\"provider-id\"}}", MediaType.APPLICATION_JSON));
        client.submit("qwen-image-3.0", "组合两图", 4, "2560*1440",
                java.util.List.of("https://example.test/second", "https://example.test/first"));
        server.verify();
    }

    @Test
    void submissionTimeoutIsNotTreatedAsAnExplicitRejection() {
        server.expect(requestTo(BASE_URL + "/services/aigc/image-generation/generation"))
                .andRespond(withStatus(HttpStatus.REQUEST_TIMEOUT));
        HttpClientErrorException timeout = assertThrows(HttpClientErrorException.class,
                () -> client.submit("model", "湖面", 1, "1024*1024", java.util.List.of()));
        assertEquals(408, timeout.getRawStatusCode());
        server.verify();
    }

    @Test
    void diagnosticIncludesStatusButOmitsProviderBodyAndUrl() {
        server.expect(requestTo(BASE_URL + "/tasks/job-1"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE)
                        .body("request details, signed URL and sensitive prompt"));
        RestClientException error = assertThrows(RestClientException.class, () -> client.query("job-1"));
        String diagnostic = ProviderFailure.describe(error);
        assertTrue(diagnostic.contains("HTTP 503"));
        assertFalse(diagnostic.contains("sensitive"));
        assertFalse(diagnostic.contains(BASE_URL));
        server.verify();
    }

    @Test
    void nullTaskIdIsNotStoredAsTheLiteralStringNull() {
        server.expect(requestTo(BASE_URL + "/services/aigc/image-generation/generation"))
                .andRespond(withSuccess("{\"output\":{\"task_id\":null}}", MediaType.APPLICATION_JSON));
        assertThrows(RestClientException.class,
                () -> client.submit("model", "湖面", 1, "1024*1024", java.util.List.of()));
        server.verify();
    }

    @Test
    void missingQueryStatusIsReportedAsAProviderError() {
        server.expect(requestTo(BASE_URL + "/tasks/job-1"))
                .andRespond(withSuccess("{\"output\":{}}", MediaType.APPLICATION_JSON));
        assertThrows(RestClientException.class, () -> client.query("job-1"));
        server.verify();
    }

    @Test
    void reportsInvalidWorkspaceEndpointWithoutIncludingProviderMessage() {
        server.expect(requestTo(BASE_URL + "/services/aigc/image-generation/generation"))
                .andRespond(withStatus(HttpStatus.BAD_REQUEST).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"code\":\"BadRequest.IllegalEndpoint\",\"request_id\":\"request-123\","
                                + "\"message\":\"upstream error detail\"}"));

        QwenImageClient.SubmissionRejectedException error = assertThrows(
                QwenImageClient.SubmissionRejectedException.class,
                () -> client.submit("qwen-image-2.1-turbo", "月下的窗台", 1, "1024*1024", java.util.List.of()));

        assertEquals("百炼接入地址无效", error.failureReason());
        assertTrue(error.getMessage().contains("request-123"));
        assertFalse(error.getMessage().contains("upstream error detail"));
        server.verify();
    }

    @Test
    void downloadsImageFromDashScopeOssAccelerateWithoutSendingApiKey() {
        String imageUrl = "https://dashscope-a717.oss-accelerate.aliyuncs.com/result.png?Expires=1000";
        byte[] image = {(byte) 0x89, 0x50, 0x4e, 0x47};
        server.expect(requestTo(imageUrl)).andExpect(method(HttpMethod.GET))
                .andExpect(headerDoesNotExist("Authorization"))
                .andRespond(withSuccess(image, MediaType.IMAGE_PNG));

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        client.download(imageUrl, output);
        assertArrayEquals(image, output.toByteArray());
        server.verify();
    }

    @Test
    void downloadsJpegImage() {
        String imageUrl = "https://dashscope-a717.oss-accelerate.aliyuncs.com/result.jpg";
        byte[] image = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0};
        server.expect(requestTo(imageUrl)).andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(image, MediaType.IMAGE_JPEG));

        ByteArrayOutputStream output = new ByteArrayOutputStream();
        client.download(imageUrl, output);
        assertArrayEquals(image, output.toByteArray());
        server.verify();
    }

    @Test
    void rejectsOversizedResultEvenWithoutContentLength() {
        String url = "https://dashscope-a717.oss-accelerate.aliyuncs.com/result.png";
        server.expect(requestTo(url)).andRespond(withSuccess(new byte[24 * 1024 * 1024 + 1], MediaType.IMAGE_PNG));
        assertThrows(ProviderFailure.class, () -> client.download(url, OutputStream.nullOutputStream()));
        server.verify();
    }
}
