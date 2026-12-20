package com.aicreationcredits.mq;

import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.config.TrafficProtection;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.infra.RedisIdWorker;
import com.aicreationcredits.service.ImageFileService;
import com.aicreationcredits.mapper.ImageTaskMapper;
import com.aicreationcredits.service.ImageTaskSettlement;
import com.aicreationcredits.service.PromptOptimizer;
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
import static org.mockito.ArgumentMatchers.anyLong;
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
    private final ImageFileService fileService = mock(ImageFileService.class);
    private final RedisIdWorker ids = mock(RedisIdWorker.class);
    private final TrafficProtection traffic = new TrafficProtection(new ObjectMapper());
    private final ImageTaskWorker worker = new ImageTaskWorker(mapper, mock(TaskPublisher.class), properties,
            client, storage, settlement, promptOptimizer, files,
            fileService, ids, traffic, mock(ApplicationEventPublisher.class));
    private final ImageTask task = new ImageTask();

    @BeforeEach
    void setUp() {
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
    }

    @Test
    void upstreamFailuresKeepNewTasksQueuedWithoutBlockingExpiryRefunds() {
        traffic.getProvider().setFailuresToOpen(1);
        task.setProviderModelName("selected-model");
        when(mapper.startTask(123L, 300)).thenReturn(1);
        when(client.submit(anyString(), anyString(), anyInt(), anyString(), any()))
                .thenThrow(new RestClientException("unavailable"));
        worker.process("123");
        worker.process("123");
        verify(mapper).startTask(123L, 300);
        verifyNoInteractions(settlement);
        when(mapper.findExpiredTasks(300)).thenReturn(List.of(task));
        worker.expireTasks();
        verify(settlement).finish(eq(task), eq(TASK_TIMED_OUT), eq(List.of()), anyString());
    }

    @Test
    void timedOutSubmissionWaitsForExpiryWithoutResubmitting() {
        task.setProviderModelName("selected-model");
        when(mapper.startTask(123L, 300)).thenReturn(1);
        when(client.submit(anyString(), anyString(), anyInt(), anyString(), anyList()))
                .thenThrow(new ResourceAccessException("response unavailable", new SocketTimeoutException()));
        worker.process("123");
        task.setStatus(TASK_RUNNING);
        worker.process("123");
        verify(client).submit(anyString(), anyString(), anyInt(), anyString(), anyList());
        verify(client, never()).query(any());
        verifyNoInteractions(settlement);
        when(mapper.findExpiredTasks(300)).thenReturn(List.of(task));
        worker.expireTasks();
        verify(settlement).finish(eq(task), eq(TASK_TIMED_OUT), eq(List.of()), anyString());
    }

    @Test
    void nextPollRecoversAfterQueryTimedOut() throws Exception {
        task.setStatus(TASK_RUNNING);
        task.setProviderTaskId("provider-id");
        when(client.query("provider-id"))
                .thenThrow(new ResourceAccessException("timeout", new SocketTimeoutException()))
                .thenReturn(completedTaskResult());
        when(mapper.claimSettlement(anyLong(), anyInt(), anyInt())).thenReturn(1);
        when(settlement.finish(eq(task), eq(TASK_SUCCEEDED), anyList(), isNull())).thenReturn(true);
        worker.process("123");
        verifyNoInteractions(settlement);
        worker.process("123");
        verify(client, times(2)).query("provider-id");
        verify(client, never()).submit(anyString(), anyString(), anyInt(), anyString(), anyList());
        verify(settlement).finish(eq(task), eq(TASK_SUCCEEDED), anyList(), isNull());
    }

    @Test
    void neverSubmitsWhenRewriteOutlivesTheTask() {
        task.setProviderModelName("selected-model");
        when(mapper.startTask(123L, 300)).thenReturn(1);
        when(promptOptimizer.optimize(123L, "窗台")).thenAnswer(call -> {
            task.setCreateTime(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(301));
            return null;
        });
        worker.process("123");
        verifyNoInteractions(client);
        verify(settlement).finish(eq(task), eq(TASK_TIMED_OUT), eq(List.of()), anyString());
    }

    @Test
    void invalidReferenceReleasesPointsBeforeSubmission() {
        task.setProviderModelName("selected-model");
        when(mapper.startTask(123L, 300)).thenReturn(1);
        when(files.findReferences(7L, 123L)).thenReturn(List.of(new ImageFile()));
        when(storage.sign(any(), any())).thenThrow(new RestClientException("签名失败"));
        worker.process("123");
        verifyNoInteractions(client);
        verify(settlement).finish(eq(task), eq(TASK_FAILED), eq(List.of()), anyString());
    }

    @Test
    void dispatchesPinnedModelOnceAcrossDuplicateDeliveries() {
        task.setProviderModelName("selected-model");
        when(mapper.startTask(123L, 300)).thenReturn(1, 0);
        when(client.submit("selected-model", "窗台", 1, "1024*1024", List.of())).thenReturn("provider-id");

        worker.process("123");
        worker.process("123");

        verify(client).submit("selected-model", "窗台", 1, "1024*1024", List.of());
        verify(mapper).saveProviderTask(123L, "provider-id", 10);
    }

    @Test
    void storesTheImageBeforeSettlingACompletedTask() throws Exception {
        task.setStatus(TASK_RUNNING);
        task.setProviderTaskId("provider-id");
        when(client.query("provider-id")).thenReturn(completedTaskResult());
        when(mapper.claimSettlement(anyLong(), anyInt(), anyInt())).thenReturn(1);
        when(settlement.finish(eq(task), eq(TASK_SUCCEEDED), anyList(), isNull())).thenReturn(true);

        worker.process("123");

        org.mockito.InOrder order = inOrder(mapper, storage, settlement);
        order.verify(mapper).claimSettlement(anyLong(), anyInt(), anyInt());
        order.verify(storage).saveOutput(any(ImageFile.class), eq("https://example.test/image.png"), eq("2026-12-05 11:15:00"));
        order.verify(settlement).finish(eq(task), eq(TASK_SUCCEEDED), argThat(images -> images.get(0).getId() == 123L), isNull());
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
    void keepsValidOutputsInOrderAcrossChoicesWhenOneDownloadFails() throws Exception {
        task.setStatus(TASK_RUNNING);
        task.setImageCount(3);
        task.setProviderTaskId("provider-id");
        when(client.query("provider-id")).thenReturn(new ObjectMapper().readTree(
                "{\"task_status\":\"SUCCEEDED\",\"choices\":["
                        + "{\"message\":{\"content\":[{\"image\":\"bad\"},{\"image\":\"first\"}]}},"
                        + "{\"message\":{\"content\":[{\"image\":\"second\"}]}}]}"));
        when(mapper.claimSettlement(anyLong(), anyInt(), anyInt())).thenReturn(1);
        when(ids.nextId(anyString())).thenReturn(456L);
        doThrow(new RestClientException("下载失败")).when(storage).saveOutput(any(), eq("bad"), any());
        when(settlement.finish(eq(task), eq(TASK_PARTIAL), anyList(), anyString())).thenReturn(true);

        worker.process("123");

        verify(settlement).finish(eq(task), eq(TASK_PARTIAL), argThat(images -> images.size() == 2
                && images.get(0).getId() == 123L && images.get(0).getOutputNo() == 1
                && images.get(1).getId() == 456L && images.get(1).getOutputNo() == 2), eq("有 1 张未生成"));
        verify(mapper, never()).releaseSettlementClaim(123L);
    }

    @Test
    void checksForOrphansWhenSettlementLosesToTimeout() throws Exception {
        task.setStatus(TASK_RUNNING);
        task.setProviderTaskId("provider-id");
        when(client.query("provider-id")).thenReturn(completedTaskResult());
        when(mapper.claimSettlement(anyLong(), anyInt(), anyInt())).thenReturn(1);
        when(settlement.finish(eq(task), eq(TASK_SUCCEEDED), anyList(), isNull())).thenReturn(false);
        worker.process("123");
        verify(fileService).deleteIfUnused(argThat(file -> file.getId() == 123L));
    }

    @Test
    void doesNotUploadWhenSettlementClaimFails() throws Exception {
        task.setStatus(TASK_RUNNING);
        task.setProviderTaskId("provider-id");
        when(client.query("provider-id")).thenReturn(completedTaskResult());
        when(mapper.claimSettlement(anyLong(), anyInt(), anyInt())).thenReturn(0);

        worker.process("123");

        verifyNoInteractions(storage);
        verify(settlement).finish(task, TASK_TIMED_OUT, List.of(), "生图超时，冻结点数已退回");
        verify(settlement, never()).finish(eq(task), eq(TASK_SUCCEEDED), any(), any());
    }

    @Test
    void releasesClaimWhenUploadFails() throws Exception {
        task.setStatus(TASK_RUNNING);
        task.setProviderTaskId("provider-id");
        when(client.query("provider-id")).thenReturn(completedTaskResult());
        when(mapper.claimSettlement(anyLong(), anyInt(), anyInt())).thenReturn(1);
        doThrow(new RestClientException("OSS 不可用")).when(storage).saveOutput(any(), any(), any());

        worker.process("123");

        verify(mapper).releaseSettlementClaim(123L);
        verifyNoInteractions(settlement);
    }

    @Test
    void releasesCreditsWithoutCallingQwenWhenOssIsMissing() {
        properties.getOss().setBucket("");
        when(mapper.startTask(123L, 300)).thenReturn(1);

        worker.process("123");

        verifyNoInteractions(client, storage);
        verify(settlement).finish(task, TASK_FAILED, List.of(), "生图 OSS 存储尚未配置");
    }

    @Test
    void submitsOptimizedPromptButKeepsOriginalOnTask() {
        task.setProviderModelName("selected-model");
        when(mapper.startTask(123L, 300)).thenReturn(1);
        when(promptOptimizer.optimize(123L, "窗台")).thenReturn("暮色中的木质窗台特写，暖光斜照，浅景深");
        when(client.submit("selected-model", "暮色中的木质窗台特写，暖光斜照，浅景深", 1, "1024*1024", List.of())).thenReturn("provider-id");

        worker.process("123");

        verify(client).submit("selected-model", "暮色中的木质窗台特写，暖光斜照，浅景深", 1, "1024*1024", List.of());
        // 只用于发送，不能回写实体：否则重试会把改写结果再改写一次。
        assertEquals("窗台", task.getPrompt());
    }

    @Test
    void fallsBackToOriginalPromptWhenRewriteFails() {
        task.setProviderModelName("selected-model");
        when(mapper.startTask(123L, 300)).thenReturn(1);
        when(promptOptimizer.optimize(123L, "窗台")).thenReturn(null);
        when(client.submit("selected-model", "窗台", 1, "1024*1024", List.of())).thenReturn("provider-id");

        worker.process("123");

        verify(client).submit("selected-model", "窗台", 1, "1024*1024", List.of());
        verify(mapper).saveProviderTask(123L, "provider-id", 10);
    }

    @Test
    void rewritesAgainForEachRetryTask() {
        task.setProviderModelName("selected-model");
        when(mapper.startTask(anyLong(), anyInt())).thenReturn(1);
        when(promptOptimizer.optimize(123L, "窗台")).thenReturn("第一次改写");
        when(promptOptimizer.optimize(456L, "窗台")).thenReturn("第二次改写");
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
