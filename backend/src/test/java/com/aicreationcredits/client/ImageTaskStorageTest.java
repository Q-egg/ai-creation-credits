package com.aicreationcredits.client;

import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.entity.ImageFile;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import com.aliyun.oss.ClientException;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.LifecycleRule;
import com.aliyun.oss.model.OSSObject;
import com.aliyun.oss.model.ObjectMetadata;
import com.aliyun.oss.model.SetBucketLifecycleRequest;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestClientException;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ImageTaskStorageTest {
    @Test
    void galleryFilesCanBeReadButNeverDeletedFromOssOrUsedAsObjectKeys() throws Exception {
        OSS oss = mock(OSS.class);
        ImageTaskStorage storage = new ImageTaskStorage(new ImageGenerationProperties(), null, oss);
        ImageFile file = new ImageFile();
        file.setObjectKey("gallery/spring/alpine-dawn.webp");
        ImageTaskStorage.StoredImage result = storage.readWithMetadata(file);
        assertEquals("image/webp", result.getContentType());
        assertEquals(result.getContentLength(), result.getResource().contentLength());
        assertTrue(storage.delete(file));
        assertThrows(RestClientException.class, () -> storage.sign(file, new java.util.Date()));
        file.setObjectKey("gallery/spring/../../application.yml");
        assertNull(storage.readWithMetadata(file));
        verifyNoInteractions(oss);
    }

    private byte[] image(String format) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB), format, bytes);
        return bytes.toByteArray();
    }

    @Test
    void storesImagesUnderTheCompletionDateAndReadsThroughTheTaskUrl() throws Exception {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.getOss().setBucket("image-test");
        OSS oss = mock(OSS.class);
        QwenImageClient qwen = mock(QwenImageClient.class);
        ImageTaskStorage storage = new ImageTaskStorage(properties, qwen, oss);
        ImageFile task = new ImageFile();
        task.setId(123L);
        task.setTaskId(123L);
        task.setCreateTime(LocalDateTime.of(2026, 12, 4, 15, 59));
        String downloadedUrl = "https://example.test/image.png";
        byte[] image = image("png");
        when(qwen.download(downloadedUrl)).thenReturn(image);

        storage.saveOutput(task, downloadedUrl, "2026-12-05 00:01:00");
        String key = task.getObjectKey();

        assertEquals("image/2026-12-5/123.png", key);
        ArgumentCaptor<InputStream> input = ArgumentCaptor.forClass(InputStream.class);
        ArgumentCaptor<ObjectMetadata> metadata = ArgumentCaptor.forClass(ObjectMetadata.class);
        verify(oss).putObject(eq("image-test"), eq(key), input.capture(), metadata.capture());
        assertArrayEquals(image, StreamUtils.copyToByteArray(input.getValue()));
        assertEquals("image/png", metadata.getValue().getContentType());
        assertEquals(image.length, metadata.getValue().getContentLength());

        task.setObjectKey(key);
        OSSObject object = new OSSObject();
        object.setObjectContent(new ByteArrayInputStream(image));
        when(oss.getObject("image-test", key)).thenReturn(object);
        try (InputStream response = storage.readWithMetadata(task).getResource().getInputStream()) {
            assertArrayEquals(image, StreamUtils.copyToByteArray(response));
        }
    }

    @Test
    void storesJpegImagesWithTheJpegSuffixAndReadsThemBack() throws Exception {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.getOss().setBucket("image-test");
        OSS oss = mock(OSS.class);
        QwenImageClient qwen = mock(QwenImageClient.class);
        ImageTaskStorage storage = new ImageTaskStorage(properties, qwen, oss);
        ImageFile task = new ImageFile();
        task.setId(123L);
        task.setTaskId(123L);
        task.setCreateTime(LocalDateTime.of(2026, 12, 4, 15, 59));
        String downloadedUrl = "https://example.test/image.jpg";
        byte[] image = image("jpg");
        when(qwen.download(downloadedUrl)).thenReturn(image);

        storage.saveOutput(task, downloadedUrl, "2026-12-05 00:01:00");
        String key = task.getObjectKey();

        assertEquals("image/2026-12-5/123.jpg", key);
        ArgumentCaptor<InputStream> input = ArgumentCaptor.forClass(InputStream.class);
        ArgumentCaptor<ObjectMetadata> metadata = ArgumentCaptor.forClass(ObjectMetadata.class);
        verify(oss).putObject(eq("image-test"), eq(key), input.capture(), metadata.capture());
        assertArrayEquals(image, StreamUtils.copyToByteArray(input.getValue()));
        assertEquals("image/jpeg", metadata.getValue().getContentType());

        task.setObjectKey(key);
        OSSObject object = new OSSObject();
        object.setObjectContent(new ByteArrayInputStream(image));
        when(oss.getObject("image-test", key)).thenReturn(object);
        try (InputStream response = storage.readWithMetadata(task).getResource().getInputStream()) {
            assertArrayEquals(image, StreamUtils.copyToByteArray(response));
        }
    }

    @Test
    void rejectsUnknownImageFormats() {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.getOss().setBucket("image-test");
        OSS oss = mock(OSS.class);
        QwenImageClient qwen = mock(QwenImageClient.class);
        ImageTaskStorage storage = new ImageTaskStorage(properties, qwen, oss);
        ImageFile task = new ImageFile();
        task.setId(123L);
        task.setTaskId(123L);
        task.setCreateTime(LocalDateTime.of(2026, 12, 4, 15, 59));
        String downloadedUrl = "https://example.test/image.bin";
        when(qwen.download(downloadedUrl)).thenReturn(new byte[]{1, 2, 3});

        assertThrows(RestClientException.class, () -> storage.saveOutput(task, downloadedUrl, null));
    }

    @Test
    void ignoresLegacyLocalImageReferences() {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.getOss().setBucket("image-test");
        ImageTaskStorage storage = new ImageTaskStorage(properties, mock(QwenImageClient.class), mock(OSS.class));
        ImageFile task = new ImageFile();
        task.setId(123L);
        task.setTaskId(123L);
        task.setObjectKey("/api/image-tasks/123/image");

        assertNull(storage.readWithMetadata(task));
    }

    @Test
    void readWithMetadataExposesLengthAndType() throws Exception {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.getOss().setBucket("image-test");
        OSS oss = mock(OSS.class);
        ImageTaskStorage storage = new ImageTaskStorage(properties, mock(QwenImageClient.class), oss);
        ImageFile task = new ImageFile();
        task.setId(123L);
        task.setTaskId(123L);
        task.setObjectKey("image/2026-12-5/123.jpg");
        byte[] image = image("jpg");
        OSSObject object = new OSSObject();
        ObjectMetadata metadata = new ObjectMetadata();
        metadata.setContentLength(image.length);
        metadata.setContentType("image/jpeg");
        object.setObjectMetadata(metadata);
        object.setObjectContent(new ByteArrayInputStream(image));
        when(oss.getObject("image-test", task.getObjectKey())).thenReturn(object);

        ImageTaskStorage.StoredImage stored = storage.readWithMetadata(task);

        assertEquals(image.length, stored.getContentLength());
        assertEquals("image/jpeg", stored.getContentType());
        try (InputStream response = stored.getResource().getInputStream()) {
            assertArrayEquals(image, StreamUtils.copyToByteArray(response));
        }
    }

    @Test
    void readWithMetadataReturnsNullWhenObjectGone() {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.getOss().setBucket("image-test");
        OSS oss = mock(OSS.class);
        ImageTaskStorage storage = new ImageTaskStorage(properties, mock(QwenImageClient.class), oss);
        ImageFile task = new ImageFile();
        task.setId(123L);
        task.setTaskId(123L);
        task.setObjectKey("image/2026-12-5/123.jpg");
        when(oss.getObject("image-test", task.getObjectKey()))
                .thenThrow(new OSSException("missing", "NoSuchKey", null, null, null, null, null));

        assertNull(storage.readWithMetadata(task));
    }

    @Test
    void deletesUnusedImagesAndHandlesOssErrors() {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.getOss().setBucket("image-test");
        OSS oss = mock(OSS.class);
        ImageTaskStorage storage = new ImageTaskStorage(properties, mock(QwenImageClient.class), oss);
        ImageFile task = new ImageFile();
        task.setId(123L);
        task.setTaskId(123L);
        task.setObjectKey("image/2026-12-5/123.jpg");

        storage.delete(task);
        verify(oss).deleteObject("image-test", task.getObjectKey());

        doThrow(new ClientException("network down")).when(oss).deleteObject(anyString(), anyString());
        assertDoesNotThrow(() -> storage.delete(task));
    }

    @Test
    void retentionAppliesItsOwnRuleAndPreservesOtherRules() {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.getOss().setBucket("image-test");
        properties.getOss().setRetentionDays(30);
        OSS oss = mock(OSS.class);
        ImageTaskStorage storage = new ImageTaskStorage(properties, mock(QwenImageClient.class), oss);
        when(oss.getBucketLifecycle("image-test")).thenReturn(Collections.singletonList(
                new LifecycleRule("other-rule", "docs/", LifecycleRule.RuleStatus.Enabled, 90)));

        storage.applyRetentionPolicy();

        ArgumentCaptor<SetBucketLifecycleRequest> captor = ArgumentCaptor.forClass(SetBucketLifecycleRequest.class);
        verify(oss).setBucketLifecycle(captor.capture());
        List<LifecycleRule> rules = captor.getValue().getLifecycleRules();
        assertEquals(2, rules.size());
        assertTrue(rules.stream().anyMatch(rule -> "other-rule".equals(rule.getId())));
        LifecycleRule own = rules.stream().filter(rule -> "ai-image-retention".equals(rule.getId()))
                .findFirst().orElseThrow();
        assertEquals("image/", own.getPrefix());
        assertEquals(30, own.getExpirationDays());
        assertEquals(LifecycleRule.RuleStatus.Enabled, own.getStatus());
    }

    @Test
    void retentionSkipsWhenItsRuleAlreadyCurrent() {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.getOss().setBucket("image-test");
        properties.getOss().setRetentionDays(30);
        OSS oss = mock(OSS.class);
        ImageTaskStorage storage = new ImageTaskStorage(properties, mock(QwenImageClient.class), oss);
        when(oss.getBucketLifecycle("image-test")).thenReturn(Collections.singletonList(
                new LifecycleRule("ai-image-retention", "image/", LifecycleRule.RuleStatus.Enabled, 30)));

        storage.applyRetentionPolicy();

        verify(oss, never()).setBucketLifecycle(any(SetBucketLifecycleRequest.class));
    }

    @Test
    void retentionTreatsMissingLifecycleAsEmpty() {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.getOss().setBucket("image-test");
        properties.getOss().setRetentionDays(30);
        OSS oss = mock(OSS.class);
        ImageTaskStorage storage = new ImageTaskStorage(properties, mock(QwenImageClient.class), oss);
        when(oss.getBucketLifecycle("image-test"))
                .thenThrow(new OSSException("none", "NoSuchLifecycle", null, null, null, null, null));

        storage.applyRetentionPolicy();

        ArgumentCaptor<SetBucketLifecycleRequest> captor = ArgumentCaptor.forClass(SetBucketLifecycleRequest.class);
        verify(oss).setBucketLifecycle(captor.capture());
        assertEquals(1, captor.getValue().getLifecycleRules().size());
    }

    @Test
    void retentionDisabledByDefaultDoesNothing() {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.getOss().setBucket("image-test");
        OSS oss = mock(OSS.class);
        ImageTaskStorage storage = new ImageTaskStorage(properties, mock(QwenImageClient.class), oss);

        storage.applyRetentionPolicy();

        verifyNoInteractions(oss);
    }
}
