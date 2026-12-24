package com.aicreationcredits.service;

import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.infra.RedisIdWorker;
import com.aicreationcredits.mapper.ImageCleanupMapper;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.utils.UserHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ImageFileServiceTest {
    private final ImageFileMapper files = mock(ImageFileMapper.class);
    private final ImageCleanupMapper cleanup = mock(ImageCleanupMapper.class);
    private final ImageTaskStorage storage = mock(ImageTaskStorage.class);
    private final ImageGenerationProperties properties = new ImageGenerationProperties();
    private final RedisIdWorker ids = mock(RedisIdWorker.class);
    private final MultipartFile upload = mock(MultipartFile.class);
    private final ImageFileService service = new ImageFileService(files, storage, properties, ids,
            new TransactionTemplate(mock(PlatformTransactionManager.class)), null, cleanup);

    @AfterEach
    void clearUser() {
        UserHolder.removeUser();
    }

    @Test
    void streamsTheUploadAndKeepsTheCleanupRecordOnRollback() throws Exception {
        UserDTO user = new UserDTO();
        user.setId(7L);
        UserHolder.saveUser(user);
        properties.setUploadTtl(Duration.ofHours(24));
        properties.getOss().setBucket("test");
        when(ids.nextId(anyString())).thenReturn(42L);
        ClassPathResource resource = new ClassPathResource("gallery/spring/alpine-dawn.webp");
        when(upload.getSize()).thenReturn(resource.contentLength());
        when(upload.getOriginalFilename()).thenReturn("reference.webp");
        when(upload.getInputStream()).thenAnswer(call -> resource.getInputStream());

        assertThrows(IllegalStateException.class, () -> service.upload(upload));
        verify(upload, never()).getBytes();
        verify(upload, times(2)).getInputStream();
        var order = inOrder(cleanup, storage, files);
        order.verify(cleanup).enqueue(eq("test"), startsWith("reference/"), anyString(), isNull(), isNull());
        order.verify(storage).saveReference(any(), any(), eq(resource.contentLength()), eq("webp"), anyString());
        order.verify(files).insert(any(ImageFile.class));
        verify(cleanup, never()).cancelUpload(any(), any(), any());
        verify(storage, never()).delete(any());
    }

    @Test
    void sizeAndExtensionAreCheckedBeforeAnyWrite() throws Exception {
        when(upload.getSize()).thenReturn(10L * 1024 * 1024 + 1);
        assertFalse(service.upload(upload).getSuccess());
        verify(upload, never()).getInputStream();
        ClassPathResource resource = new ClassPathResource("gallery/spring/alpine-dawn.webp");
        when(upload.getSize()).thenReturn(resource.contentLength());
        when(upload.getOriginalFilename()).thenReturn("fake.png");
        when(upload.getInputStream()).thenReturn(resource.getInputStream());
        assertFalse(service.upload(upload).getSuccess());
        verifyNoInteractions(storage, cleanup, files, ids);
    }
}
