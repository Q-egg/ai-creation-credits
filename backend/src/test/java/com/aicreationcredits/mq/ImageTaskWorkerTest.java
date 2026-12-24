package com.aicreationcredits.mq;

import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.config.TrafficProtection;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.service.ImageTransferService;
import com.aicreationcredits.mapper.ImageTaskMapper;
import com.aicreationcredits.service.ImageTaskSettlement;
import com.aicreationcredits.service.PromptOptimizer;
import com.aicreationcredits.service.ModelCalls;
import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.client.QwenImageClient;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

import java.net.SocketTimeoutException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static com.aicreationcredits.constants.ImageTaskConstants.*;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class ImageTaskWorkerTest {
    private final ImageTaskMapper mapper = mock(ImageTaskMapper.class);
    private final QwenImageClient client = mock(QwenImageClient.class);
    private final ImageTaskStorage storage = mock(ImageTaskStorage.class);
    private final ImageTaskSettlement settlement = mock(ImageTaskSettlement.class);
    private final ImageGenerationProperties properties = new ImageGenerationProperties();
    private final PromptOptimizer promptOptimizer = mock(PromptOptimizer.class);
    private final ImageFileMapper files = mock(ImageFileMapper.class);
    private final ImageTransferService transfers = mock(ImageTransferService.class);
    private final ImageTaskSchedule schedule = mock(ImageTaskSchedule.class);
    private final ImageTaskExecutors executors = mock(ImageTaskExecutors.class);
    private final TrafficProtection traffic = new TrafficProtection(new ObjectMapper());
    private final ModelCalls calls = mock(ModelCalls.class);
    private final ImageTaskWorker worker = new ImageTaskWorker(mapper, properties, client, storage, settlement,
            promptOptimizer, files, traffic, mock(ApplicationEventPublisher.class), transfers, schedule, executors, calls);
    private final ImageTask task = new ImageTask();

    @BeforeEach
    void setUp() {
        traffic.initialize();
        properties.setBaseUrl("https://example.test");
        properties.setApiKey("test-key");
        properties.getOss().setEndpoint("https://oss-cn-beijing.aliyuncs.com");
        properties.getOss().setRegion("cn-beijing");
        properties.getOss().setBucket("test-bucket");
        properties.getOss().setAccessKeyId("test-id");
        properties.getOss().setAccessKeySecret("test-secret");
        task.setId(123L);
        task.setUserId(7L);
        task.setPrompt("窗台");
        task.setStatus(TASK_QUEUED);
        when(mapper.selectById(123L)).thenReturn(task);
        when(mapper.acquireWork(any(), anyInt(), anyInt())).thenReturn(1);
        when(calls.submit(any(), any())).thenAnswer(call -> {
            call.getArgument(1, Runnable.class).run();
            return true;
        });
        when(executors.execute(any(), any())).thenAnswer(call -> {
            call.getArgument(1, Runnable.class).run();
            return true;
        });
    }

    @Test
    void upstreamFailuresKeepNewTasksQueuedWithoutBlockingExpiryRefunds() {
        traffic.getProvider().setFailuresToOpen(1);
        traffic.initialize();
        task.setProviderModelName("selected-model");
        when(client.submit(anyString(), anyString(), anyInt(), anyString(), any()))
                .thenThrow(new RestClientException("unavailable"));
        worker.process("123");
        worker.process("123");
        verify(calls).submit(eq(task), any());
        verifyNoInteractions(settlement);
        when(mapper.findExpiredTasks(300)).thenReturn(List.of(task));
        worker.expireTasks();
        verify(settlement).expire(task);
    }

    @Test
    void timedOutSubmissionWaitsForExpiryWithoutResubmitting() {
        task.setProviderModelName("selected-model");
        when(client.submit(anyString(), anyString(), anyInt(), anyString(), anyList()))
                .thenThrow(new ResourceAccessException("response unavailable", new SocketTimeoutException()));
        worker.process("123");
        task.setSubmittedAt(LocalDateTime.now(ZoneOffset.UTC));
        worker.process("123:1");
        verify(schedule).receipt(123L);
        verify(client).submit(anyString(), anyString(), anyInt(), anyString(), anyList());
        verify(client, never()).query(any());
        verifyNoInteractions(settlement);
        when(mapper.findExpiredTasks(300)).thenReturn(List.of(task));
        worker.expireTasks();
        verify(settlement).expire(task);
    }

    @Test
    void nextPollRecoversAfterQueryTimedOut() throws Exception {
        task.setStatus(TASK_RUNNING);
        task.setProviderTaskId("provider-id");
        when(client.query("provider-id"))
                .thenThrow(new ResourceAccessException("timeout", new SocketTimeoutException()))
                .thenReturn(completedTaskResult());
        when(transfers.begin(task, 1)).thenReturn(true);
        worker.process("123");
        verifyNoInteractions(settlement);
        worker.process("123:1");
        verify(client, times(2)).query("provider-id");
        verify(client, never()).submit(anyString(), anyString(), anyInt(), anyString(), anyList());
        verify(transfers).receive(eq(task), any());
    }

    @Test
    void neverSubmitsWhenRewriteOutlivesTheTask() {
        task.setProviderModelName("selected-model");
        doReturn(true).when(calls).submit(eq(task), any());
        worker.process("123");
        verify(promptOptimizer).optimize(7L, 123L, "窗台");
        verifyNoInteractions(client);
        verifyNoInteractions(settlement);
    }

    @Test
    void invalidReferenceReleasesPointsBeforeSubmission() {
        task.setProviderModelName("selected-model");
        when(files.findReferences(7L, 123L)).thenReturn(List.of(new ImageFile()));
        when(storage.sign(any(), any())).thenThrow(new RestClientException("签名失败"));
        worker.process("123");
        verifyNoInteractions(client);
        verify(settlement).finish(eq(task), eq(TASK_FAILED), eq(List.of()), anyString());
    }

    @Test
    void dispatchesPinnedModelOnceAcrossDuplicateDeliveries() {
        task.setProviderModelName("selected-model");
        when(client.submit("selected-model", "窗台", 1, "1024*1024", List.of())).thenReturn("provider-id");

        worker.process("123");
        worker.process("123");

        verify(client).submit("selected-model", "窗台", 1, "1024*1024", List.of());
        verify(calls).accepted(task, "provider-id", 10);
    }

    @Test
    void storesTheImageBeforeSettlingACompletedTask() throws Exception {
        task.setStatus(TASK_RUNNING);
        task.setProviderTaskId("provider-id");
        when(client.query("provider-id")).thenReturn(completedTaskResult());
        when(transfers.begin(task, 1)).thenReturn(true);
        worker.process("123");
        org.mockito.InOrder order = inOrder(client, transfers);
        order.verify(client).query("provider-id");
        order.verify(transfers).begin(task, 1);
        order.verify(transfers).receive(eq(task), any());
        verifyNoInteractions(settlement);
    }

    @ParameterizedTest
    @CsvSource({"1:1,1024*1024,2048*2048", "4:3,1152*864,2304*1728", "3:4,864*1152,1728*2304",
            "16:9,1280*720,2560*1440", "9:16,720*1280,1440*2560", "3:2,1248*832,2496*1664",
            "2:3,832*1248,1664*2496", "21:9,1456*624,2912*1248"})
    void mapsEachQualityAndAspectRatio(String ratio, String standard, String high) {
        task.setAspectRatio(ratio);
        assertEquals(standard, ImageTaskWorker.outputSize(task));
        task.setQuality("2K");
        assertEquals(high, ImageTaskWorker.outputSize(task));
    }

    @Test
    void recoversReceiptAfterDatabaseFailureWithoutPayingTwice() {
        task.setSubmittedAt(LocalDateTime.now(ZoneOffset.UTC));
        task.setStatus(TASK_RUNNING);
        when(schedule.receipt(123L)).thenReturn("paid");
        worker.process("123");
        verifyNoInteractions(client);
        verify(schedule).index(123L, 10);
    }

    @Test
    void refundsStillRunWhenProviderConfigurationIsMissing() {
        properties.setApiKey("");
        when(mapper.findExpiredTasks(300)).thenReturn(List.of(task));
        worker.expireTasks();
        verify(settlement).expire(task);
    }

    @Test
    void doesNotUploadWhenSettlementClaimFails() throws Exception {
        task.setStatus(TASK_RUNNING);
        task.setProviderTaskId("provider-id");
        when(client.query("provider-id")).thenReturn(completedTaskResult());
        worker.process("123");
        verify(transfers).begin(task, 1);
        verify(transfers, never()).receive(any(), any());
        verifyNoInteractions(storage, settlement);
    }

    @Test
    void oldMessageCannotAdvanceNewerStage() {
        task.setWorkVersion(3);
        worker.process("123:2");
        verifyNoInteractions(executors, client, settlement);
    }

    @Test
    void releasesCreditsWithoutCallingQwenWhenOssIsMissing() {
        properties.getOss().setBucket("");

        worker.process("123");

        verifyNoInteractions(client, storage);
        verify(settlement).finish(task, TASK_FAILED, List.of(), "生图 OSS 存储尚未配置");
    }

    @Test
    void submitsOptimizedPromptButKeepsOriginalOnTask() {
        task.setProviderModelName("selected-model");
        when(promptOptimizer.optimize(7L, 123L, "窗台")).thenReturn("暮色中的木质窗台特写，暖光斜照，浅景深");
        when(client.submit("selected-model", "暮色中的木质窗台特写，暖光斜照，浅景深", 1, "1024*1024", List.of())).thenReturn("provider-id");

        worker.process("123");

        verify(client).submit("selected-model", "暮色中的木质窗台特写，暖光斜照，浅景深", 1, "1024*1024", List.of());
        // 只用于发送，不能回写实体：否则重试会把改写结果再改写一次。
        assertEquals("窗台", task.getPrompt());
    }

    @Test
    void fallsBackToOriginalPromptWhenRewriteFails() {
        task.setProviderModelName("selected-model");
        when(promptOptimizer.optimize(7L, 123L, "窗台")).thenReturn(null);
        when(client.submit("selected-model", "窗台", 1, "1024*1024", List.of())).thenReturn("provider-id");

        worker.process("123");

        verify(client).submit("selected-model", "窗台", 1, "1024*1024", List.of());
        verify(calls).accepted(task, "provider-id", 10);
    }

    @Test
    void rewritesAgainForEachRetryTask() {
        task.setProviderModelName("selected-model");
        when(promptOptimizer.optimize(7L, 123L, "窗台")).thenReturn("第一次改写");
        when(promptOptimizer.optimize(7L, 456L, "窗台")).thenReturn("第二次改写");
        when(client.submit(anyString(), anyString(), anyInt(), anyString(), anyList())).thenReturn("provider-1", "provider-2");

        worker.process("123");

        ImageTask retry = new ImageTask();
        retry.setId(456L);
        retry.setUserId(7L);
        retry.setPrompt("窗台");
        retry.setStatus(TASK_QUEUED);
        retry.setProviderModelName("selected-model");
        when(mapper.selectById(456L)).thenReturn(retry);
        worker.process("456");

        verify(client).submit("selected-model", "第一次改写", 1, "1024*1024", List.of());
        verify(client).submit("selected-model", "第二次改写", 1, "1024*1024", List.of());
    }

    @Test
    void reportsCopyrightReasonWhenProviderBlocksTheOutput() throws Exception {
        task.setStatus(TASK_RUNNING);
        task.setProviderTaskId("provider-id");
        when(client.query("provider-id")).thenReturn(failedTaskResult("IPInfringementSuspect"));

        worker.process("123");

        verify(settlement).finish(task, TASK_FAILED, List.of(), "提示词涉嫌侵犯版权 IP，冻结点数已退回");
    }

    @Test
    void reportsModerationReasonWhenOutputInspectionFails() throws Exception {
        task.setStatus(TASK_RUNNING);
        task.setProviderTaskId("provider-id");
        when(client.query("provider-id")).thenReturn(failedTaskResult("OutputDataInspectionFailed"));

        worker.process("123");

        verify(settlement).finish(task, TASK_FAILED, List.of(), "提示词或生成结果未通过内容审核，冻结点数已退回");
    }

    @Test
    void fallsBackToGenericReasonForUnknownFailureCode() throws Exception {
        task.setStatus(TASK_RUNNING);
        task.setProviderTaskId("provider-id");
        when(client.query("provider-id")).thenReturn(failedTaskResult("SomethingNew"));

        worker.process("123");

        verify(settlement).finish(task, TASK_FAILED, List.of(), "模型未能生成图片，冻结点数已退回");
    }

    private static JsonNode failedTaskResult(String code) throws Exception {
        return new ObjectMapper().readTree(
                "{\"task_status\":\"FAILED\",\"code\":\"" + code + "\",\"message\":\"provider said no\"}");
    }

    private static JsonNode completedTaskResult() throws Exception {
        return new ObjectMapper().readTree(
                "{\"task_status\":\"SUCCEEDED\",\"end_time\":\"2026-12-05 11:15:00\","
                        + "\"choices\":[{\"message\":{\"content\":["
                        + "{\"image\":\"https://example.test/image.png\"}]}}]}");
    }
}
