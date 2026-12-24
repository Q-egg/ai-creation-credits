package com.aicreationcredits.service;

import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.mapper.PostMapper;
import com.aicreationcredits.service.community.CommunityImages;
import com.aicreationcredits.vo.ImageDownloadVO;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ImagePreviewsTest {
    private final ImageFileMapper files = mock(ImageFileMapper.class);
    private final ImageTaskStorage storage = mock(ImageTaskStorage.class);
    private final ImagePreviews previews = new ImagePreviews(files, storage);
    private final ImageFile file = new ImageFile();
    private final String key = "image/2026-12-8/42.png";

    @Test
    void preparesThumbnailsAndKeepsOnDemandFallbackAndOriginalSizeSeparate() throws Exception {
        file.setId(42L);
        file.setObjectKey(key);
        ByteArrayOutputStream raw = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2400, 1200, BufferedImage.TYPE_INT_ARGB), "png", raw);
        when(storage.readWithMetadata(file)).thenReturn(new ImageTaskStorage.StoredImage(
                new ByteArrayResource(raw.toByteArray()), raw.size(), "image/png"));
        when(files.missingThumbnails()).thenReturn(List.of(file));
        when(files.claimThumbnail(key)).thenReturn(1);
        previews.prepare();
        verify(files).saveThumbnail(eq(key), any(byte[].class));
        ImageDownloadVO thumb = new ImagePreviews(files, storage).preview(file, true);
        assertEquals("image/jpeg", thumb.getContentType());
        BufferedImage small = ImageIO.read(thumb.getResource().getInputStream());
        assertEquals(560, small.getWidth());
        assertEquals(280, small.getHeight());
        assertEquals(1440, ImageIO.read(previews.preview(file, false).getResource().getInputStream()).getWidth());
    }

    @Test
    void rechecksVisibilityOnCacheHitsAndSkipsTheOriginalWhenPrepared() {
        file.setId(42L);
        file.setObjectKey(key);
        PostMapper posts = mock(PostMapper.class);
        CommunityImages images = new CommunityImages(posts, files, null, previews);
        when(posts.file(anyLong(), eq(123L), eq(false))).thenReturn(file, null);
        when(files.thumbnail(key)).thenReturn(Optional.of(new byte[]{1, 2}));
        assertEquals(2, images.image(123L, false, true).getContentLength());
        assertNull(images.image(123L, false, true));
        verifyNoInteractions(storage);
    }
}
