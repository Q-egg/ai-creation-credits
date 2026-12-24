package com.aicreationcredits.service;

import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.common.Result;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.config.TrafficProtection;
import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.dto.ImageTaskDTO;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.infra.RedisIdWorker;
import com.aicreationcredits.mq.ImageTaskSchedule;
import com.aicreationcredits.mapper.ImageTaskMapper;
import com.aicreationcredits.service.impl.ImageTaskServiceImpl;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.ImageDownloadVO;
import com.aicreationcredits.vo.ImageTaskVO;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.InputStreamResource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.RestClientException;

import java.io.ByteArrayInputStream;
import java.time.LocalDateTime;
import java.util.List;

import static com.aicreationcredits.constants.ImageTaskConstants.TASK_RUNNING;
import static com.aicreationcredits.constants.ImageTaskConstants.TASK_FAILED;
import static com.aicreationcredits.constants.ImageTaskConstants.TASK_SUCCEEDED;
import static com.aicreationcredits.constants.RedisConstants.IMAGE_TASK_ID_PREFIX;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ImageTaskServiceTest {

    private final ImagePricingService pricing = mock(ImagePricingService.class);
    private final ImageTaskMapper mapper = mock(ImageTaskMapper.class);
    private final ImageFileMapper files = mock(ImageFileMapper.class);
    private final ImageTaskStorage storage = mock(ImageTaskStorage.class);
    private final ImageFileService downloads = new ImageFileService(files, storage, null, null, null, null, null);
    private final RedisIdWorker ids = mock(RedisIdWorker.class);
    private final ImageGenerationProperties properties = new ImageGenerationProperties();
    private final ImageTaskServiceImpl service = new ImageTaskServiceImpl();

    @BeforeEach
    void setUp() {
        ModelCalls calls = mock(ModelCalls.class);
        when(calls.admit(any())).thenReturn(true);
        ReflectionTestUtils.setField(service, "modelCalls", calls);
        ReflectionTestUtils.setField(service, "schedule", mock(ImageTaskSchedule.class));
        ReflectionTestUtils.setField(service, "traffic", new TrafficProtection(new ObjectMapper()));
        ReflectionTestUtils.setField(service, "pricing", pricing);
        ReflectionTestUtils.setField(service, "baseMapper", mapper);
        ReflectionTestUtils.setField(service, "files", files);
        ReflectionTestUtils.setField(service, "posts", mock(com.aicreationcredits.mapper.PostMapper.class));
        ReflectionTestUtils.setField(service, "redisIdWorker", ids);
        ReflectionTestUtils.setField(service, "imageGenerationProperties", properties);
        when(mapper.lockActiveProject(7L, 8L)).thenReturn(8L);
        UserDTO user = new UserDTO();
        user.setId(7L);
        UserHolder.saveUser(user);
    }

    @AfterEach
    void clearUser() {
        UserHolder.removeUser();
    }

    private ImageFile succeededTask() {
        ImageFile task = new ImageFile();
        task.setId(91002L);
        task.setUserId(7L);
        task.setTaskId(91002L);
        task.setObjectKey("image/2026-12-8/91002.jpg");
        task.setCreateTime(LocalDateTime.of(2026, 12, 8, 2, 0));
        return task;
    }

    @Test
    void historyReportsMessageAndImageTotalsEvenWhenThePageIsEmpty() {
        when(mapper.queryMessages(any(), eq(7L), eq(8L), eq("asc"))).thenAnswer(call -> {
            Page<Long> page = call.getArgument(0);
            page.setTotal(12);
            return List.of();
        });
        when(mapper.countHistoryImages(7, 8L)).thenReturn(15L);
        JsonNode result = new ObjectMapper().valueToTree(service.queryImageHistory("8", "asc", 3, 10));
        assertTrue(result.get("data").isArray());
        assertEquals(12, result.get("total").asInt());
        assertEquals(15, result.get("imageTotal").asInt());
        assertEquals("排序方式错误", service.queryImageHistory("8", "wrong", 1, 10).getErrorMsg());
    }

    @Test
    void permanentlyRemovedOutputsKeepTheirPaidSlots() {
        ImageFile removed = succeededTask();
        removed.setPurged(true);
        ImageTask source = retrySource(TASK_SUCCEEDED);
        ImageTaskVO.Image placeholder = new ImageTaskVO.Image(removed);
        assertTrue(placeholder.isDeleted());
        assertNull(placeholder.getImageUrl());
        ImageTaskVO.Message message = new ImageTaskVO.Message(List.of(source), List.of(placeholder));
        assertEquals(TASK_SUCCEEDED, message.getMessageStatus());
        assertNull(message.getImageUrl());
        when(mapper.selectOne(any())).thenReturn(source);
        when(mapper.queryAttempts(7, null, List.of(100L))).thenReturn(List.of(source));
        when(files.findOutputs(7, List.of(100L))).thenReturn(List.of(removed));
        ImageTaskDTO options = new ImageTaskDTO();
        options.setAction("RETRY");
        options.setSourceTaskId("100");
        assertEquals("该消息已全部生成，无需补图", service.estimate(options).getErrorMsg());
    }

    @Test
    void downloadReturnsNullWhenTaskMissingOrDeleted() {
        when(files.findAvailable(7, List.of(91002L), false)).thenReturn(List.of());
        assertNull(downloads.loadImage(91002L, ImageFileService.Scope.TASK_FIRST));
    }

    @Test
    void taskPathRejectsTheSecondImageOfAnotherTask() {
        ImageFile task = succeededTask();
        task.setTaskId(91001L);
        when(files.findAvailable(7, List.of(91002L), false)).thenReturn(List.of(task));
        assertNull(downloads.loadImage(91002L, ImageFileService.Scope.TASK_FIRST));
    }

    @Test
    void downloadReturnsNullWhenImageGone() {
        ImageFile task = succeededTask();
        when(files.findAvailable(7, List.of(91002L), false)).thenReturn(List.of(task));
        when(storage.readWithMetadata(task)).thenReturn(null);
        assertNull(downloads.loadImage(91002L, ImageFileService.Scope.TASK_FIRST));
    }

    @Test
    void downloadBuildsJpegPayloadWithFileNameLengthAndType() {
        ImageFile task = succeededTask();
        when(files.findAvailable(7, List.of(91002L), false)).thenReturn(List.of(task));
        when(storage.readWithMetadata(task)).thenReturn(new ImageTaskStorage.StoredImage(
                new InputStreamResource(new ByteArrayInputStream(new byte[4])), 4, "image/jpeg"));

        ImageDownloadVO download = downloads.loadImage(91002L, ImageFileService.Scope.TASK_FIRST);

        // createTime 为 UTC 2026-12-08 02:00，对应上海时区 2026-12-08。
        assertEquals("ai-image-20261208-91002.jpg", download.getFileName());
        assertEquals(4, download.getContentLength());
        assertEquals("image/jpeg", download.getContentType());
    }

    @Test
    void downloadBuildsPngPayloadAndFallsBackWhenMetadataTypeMissing() {
        ImageFile task = succeededTask();
        task.setObjectKey("image/2026-12-8/91002.png");
        when(files.findAvailable(7, List.of(91002L), false)).thenReturn(List.of(task));
        when(storage.readWithMetadata(task)).thenReturn(new ImageTaskStorage.StoredImage(
                new InputStreamResource(new ByteArrayInputStream(new byte[4])), 4, null));

        ImageDownloadVO download = downloads.loadImage(91002L, ImageFileService.Scope.TASK_FIRST);

        assertEquals("ai-image-20261208-91002.png", download.getFileName());
        assertEquals("image/png", download.getContentType());
    }

    @Test
    void downloadPropagatesStorageFailure() {
        ImageFile task = succeededTask();
        when(files.findAvailable(7, List.of(91002L), false)).thenReturn(List.of(task));
        when(storage.readWithMetadata(task)).thenThrow(new RestClientException("OSS 图片读取失败"));
        assertThrows(RestClientException.class, () -> downloads.loadImage(91002L, ImageFileService.Scope.TASK_FIRST));
    }

    private ImageTaskDTO request() {
        ImageTaskDTO dto = new ImageTaskDTO();
        dto.setRequestId("req-2");
        dto.setEstimateId("123");
        return dto;
    }

    private void configureProvider() {
        properties.setBaseUrl("https://example.test");
        properties.setApiKey("key");
        ImageGenerationProperties.Oss oss = properties.getOss();
        oss.setEndpoint("oss-cn-test.aliyuncs.com");
        oss.setRegion("cn-test");
        oss.setBucket("image-test");
        oss.setAccessKeyId("id");
        oss.setAccessKeySecret("secret");
        ImageGenerationProperties.Model model = new ImageGenerationProperties.Model();
        model.setModelName("wanx-test");
        model.setCostPoints(3);
        properties.getModels().put("normal", model);
    }

    private ImageTask retrySource(int status) {
        ImageTask source = new ImageTask();
        source.setId(100L);
        source.setUserId(7L);
        source.setProjectId(8L);
        source.setStatus(status);
        source.setModelCode("standard");
        source.setPrompt("银色拱门倒映在暮色中的盐湖上");
        source.setCreateTime(LocalDateTime.of(2026, 12, 8, 2, 0));
        if (status != TASK_RUNNING) source.setFinishTime(source.getCreateTime().plusSeconds(1));
        return source;
    }

    @Test
    void regenerateFromRetryRestoresTheOriginalCountAndCreatesANewMessage() {
        configureProvider();
        ImageTask source = retrySource(TASK_SUCCEEDED);
        ImageTask original = retrySource(TASK_SUCCEEDED);
        original.setImageCount(4);
        source.setId(101L);
        source.setRootTaskId(100L);
        when(pricing.quote(any(), eq(false))).thenReturn(Result.ok(ImagePricingService.calculate(30, 2, original)));
        when(mapper.selectOne(any())).thenReturn(source);
        when(mapper.queryAttempts(7, null, List.of(100L))).thenReturn(List.of(original, source));
        when(mapper.lockAvailablePoints(7)).thenReturn(1000L);
        when(ids.nextId(IMAGE_TASK_ID_PREFIX)).thenReturn(91003L);
        when(mapper.freezePoints(eq(7L), anyInt())).thenReturn(1);
        when(mapper.insert(any(ImageTask.class))).thenReturn(1);
        when(mapper.insertFreezeLedger(eq(7L), anyLong(), anyInt(), anyInt())).thenReturn(1);

        Result<ImageTaskVO> result = service.submitImageTask(request(), "REGENERATE", "101");

        assertTrue(result.getSuccess());
        assertEquals("91003", result.getData().getTaskId());
        assertEquals("91003", result.getData().getMessageTaskId());
        ArgumentCaptor<ImageTask> captor = ArgumentCaptor.forClass(ImageTask.class);
        verify(mapper).insert(captor.capture());
        ImageTask created = captor.getValue();
        assertEquals(101L, created.getRetrySourceTaskId());
        assertNull(created.getRootTaskId());
        assertEquals(4, created.getImageCount());
        assertEquals(source.getPrompt(), created.getPrompt());
        assertEquals(8L, created.getProjectId());
        assertEquals("normal", created.getModelCode());
        assertEquals("123", created.getEstimateId());
        assertEquals(2, created.getComplexityLevel());
        assertEquals(152, created.getCostPoints());
    }

    @Test
    void rejectsBacklogBeforeFreezingPoints() {
        configureProvider();
        ImageTask source = retrySource(TASK_FAILED);
        when(mapper.selectOne(any())).thenReturn(source);
        when(mapper.queryAttempts(7, null, List.of(100L))).thenReturn(List.of(source));
        when(pricing.quote(any(), eq(false))).thenReturn(Result.ok(ImagePricingService.calculate(30, 1, source)));
        when(mapper.lockAvailablePoints(7)).thenReturn(1000L);
        when(mapper.backlogFull(properties.getMaxPendingTasks())).thenReturn(true);

        Result<ImageTaskVO> result = service.submitImageTask(request(), "REGENERATE", "100");

        assertEquals("生图任务积压，请稍后再试", result.getErrorMsg());
        verify(mapper, org.mockito.Mockito.never()).freezePoints(eq(7L), anyInt());
    }

    @Test
    void ambiguousLegacyRequestDoesNotCreateAnotherTask() {
        when(mapper.selectList(any())).thenReturn(List.of(new ImageTask(), new ImageTask()));
        Result<ImageTaskVO> result = service.submitImageTask(request(), "RETRY", "100");
        assertFalse(result.getSuccess());
        assertTrue(result.getErrorMsg().contains("历史请求编号冲突"));
    }

    @Test
    void retryRejectsPendingTask() {
        ImageTask source = retrySource(TASK_RUNNING);
        when(mapper.selectOne(any())).thenReturn(source);

        Result<ImageTaskVO> result = service.submitImageTask(request(), "RETRY", "100");

        assertEquals("当前任务尚未结束", result.getErrorMsg());
    }

    @Test
    void retryRejectsNonCurrentTask() {
        ImageTask source = retrySource(TASK_SUCCEEDED);
        ImageTask newer = retrySource(TASK_SUCCEEDED);
        newer.setId(124L);
        when(mapper.selectOne(any())).thenReturn(source);
        when(mapper.queryAttempts(7, null, List.of(100L))).thenReturn(List.of(source, newer));

        Result<ImageTaskVO> result = service.submitImageTask(request(), "RETRY", "100");

        assertEquals("消息已更新，请刷新后重试", result.getErrorMsg());
    }

    @Test
    void retryRejectsMissingOrDeletedTask() {
        when(mapper.selectOne(any())).thenReturn(null);

        Result<ImageTaskVO> result = service.submitImageTask(request(), "RETRY", "100");

        assertEquals("生图任务不存在", result.getErrorMsg());
    }
}
