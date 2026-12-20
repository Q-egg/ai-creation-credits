package com.aicreationcredits.controller.user;

import com.aicreationcredits.exception.WebExceptionAdvice;
import com.aicreationcredits.service.AssetService;
import com.aicreationcredits.service.ImageTaskStreams;
import com.aicreationcredits.service.ImageFileService;
import com.aicreationcredits.service.IImageTaskService;
import com.aicreationcredits.vo.ImageDownloadVO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.InputStreamResource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClientException;

import java.io.ByteArrayInputStream;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ImageDownloadEndpointTest {

    private final IImageTaskService imageTaskService = mock(IImageTaskService.class);
    private final ImageFileService files = mock(ImageFileService.class);
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders.standaloneSetup(new ImageTaskController(imageTaskService, files, mock(ImageTaskStreams.class)),
                new AssetController(mock(AssetService.class), files))
                .setControllerAdvice(new WebExceptionAdvice())
                .build();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/image-tasks", "/assets"})
    void downloadSendsAttachmentWithLengthTypeAndNoStore(String path) throws Exception {
        byte[] image = {1, 2, 3, 4};
        when(files.loadImage(91002L, path.equals("/assets") ? ImageFileService.Scope.ASSET : ImageFileService.Scope.TASK_FIRST)).thenReturn(new ImageDownloadVO(
                new InputStreamResource(new ByteArrayInputStream(image)), 4, "image/jpeg",
                "ai-image-20261208-91002.jpg"));

        mockMvc.perform(get(path + "/91002/download"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"ai-image-20261208-91002.jpg\""))
                .andExpect(header().string("Content-Type", "image/jpeg"))
                .andExpect(header().string("Content-Length", "4"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().bytes(image));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/image-tasks", "/assets"})
    void missingForeignUnsuccessfulOrDeletedImageIs404(String path) throws Exception {
        when(files.loadImage(91002L, path.equals("/assets") ? ImageFileService.Scope.ASSET : ImageFileService.Scope.TASK_FIRST)).thenReturn(null);
        mockMvc.perform(get(path + "/91002/download"))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/image-tasks", "/assets"})
    void ossFailureIs502(String path) throws Exception {
        when(files.loadImage(91002L, path.equals("/assets") ? ImageFileService.Scope.ASSET : ImageFileService.Scope.TASK_FIRST)).thenThrow(new RestClientException("OSS 图片读取失败"));
        mockMvc.perform(get(path + "/91002/download"))
                .andExpect(status().isBadGateway())
                .andExpect(content().string(""));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/image-tasks", "/assets"})
    void viewSendsInlineImageWithoutAttachment(String path) throws Exception {
        byte[] image = {1, 2, 3, 4};
        when(files.loadImage(91002L, path.equals("/assets") ? ImageFileService.Scope.ASSET : ImageFileService.Scope.TASK_FIRST)).thenReturn(new ImageDownloadVO(
                new InputStreamResource(new ByteArrayInputStream(image)), 4, "image/png",
                "ai-image-20261208-91002.png"));

        mockMvc.perform(get(path + "/91002/image"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Content-Disposition"))
                .andExpect(header().string("Content-Type", "image/png"))
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(content().bytes(image));
    }

    @ParameterizedTest
    @ValueSource(strings = {"/image-tasks", "/assets"})
    void viewOfMissingForeignUnsuccessfulOrDeletedImageIs404(String path) throws Exception {
        when(files.loadImage(91002L, path.equals("/assets") ? ImageFileService.Scope.ASSET : ImageFileService.Scope.TASK_FIRST)).thenReturn(null);
        mockMvc.perform(get(path + "/91002/image"))
                .andExpect(status().isNotFound());
    }

    @ParameterizedTest
    @ValueSource(strings = {"/image-tasks", "/assets"})
    void viewOssFailureIs502(String path) throws Exception {
        when(files.loadImage(91002L, path.equals("/assets") ? ImageFileService.Scope.ASSET : ImageFileService.Scope.TASK_FIRST)).thenThrow(new RestClientException("OSS 图片读取失败"));
        mockMvc.perform(get(path + "/91002/image"))
                .andExpect(status().isBadGateway())
                .andExpect(content().string(""));
    }
}
