package com.aicreationcredits.service;

import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.entity.ImageCleanup;
import com.aicreationcredits.mapper.ImageCleanupMapper;
import com.aicreationcredits.mapper.ImageFileMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClientException;

import java.util.List;

import static org.mockito.Mockito.*;

class ImageCleanupServiceTest {
    private final ImageCleanupMapper mapper = mock(ImageCleanupMapper.class);
    private final ImageTaskStorage storage = mock(ImageTaskStorage.class);
    private final ImageGenerationProperties properties = new ImageGenerationProperties();
    private final ImageCleanupService service = new ImageCleanupService(mock(ImageFileMapper.class), mapper,
            storage, properties, null);
    private final ImageCleanup item = new ImageCleanup();

    @BeforeEach
    void setUp() {
        ImageGenerationProperties.Oss oss = properties.getOss();
        oss.setBucket("test");
        oss.setEndpoint("local");
        oss.setRegion("test");
        oss.setAccessKeyId("key");
        oss.setAccessKeySecret("secret");
        item.setObjectKey("image/2026-12-8/91002.jpg");
        when(mapper.due("test")).thenReturn(List.of(item));
        when(mapper.claim(item)).thenReturn(1);
        when(storage.matches(item)).thenReturn(true);
    }

    @Test
    void rechecksNewReferencesBeforeDeleting() {
        when(mapper.referenced(item.getObjectKey())).thenReturn(true);
        service.removeDue();
        verify(storage, never()).delete(any());
        verify(mapper).discard(item);
    }

    @Test
    void retryMarkerSurvivesErrorsAndOnlyTheClaimantCanFinish() {
        when(mapper.claim(item)).thenReturn(0, 1, 1);
        doThrow(new RestClientException("timeout")).doNothing().when(storage).delete(item.getObjectKey());
        service.removeDue();
        verifyNoInteractions(storage);
        service.removeDue();
        verify(mapper, never()).discard(item);
        service.removeDue();
        verify(storage, times(2)).delete(item.getObjectKey());
        verify(mapper).discard(item);
    }

    @Test
    void cancelsInventoryDeletionsWhenScanIsDisabled() {
        item.setEtag("previous");
        service.scan();
        service.removeDue();
        verifyNoInteractions(storage);
        verify(mapper).discard(item);
    }
}
