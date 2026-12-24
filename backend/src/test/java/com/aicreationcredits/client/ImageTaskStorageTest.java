package com.aicreationcredits.client;

import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.entity.ImageCleanup;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.entity.ImageTransfer;
import com.aliyun.oss.ClientException;
import com.aliyun.oss.OSS;
import com.aliyun.oss.OSSException;
import com.aliyun.oss.model.LifecycleRule;
import com.aliyun.oss.model.ListObjectsV2Request;
import com.aliyun.oss.model.ListObjectsV2Result;
import com.aliyun.oss.model.OSSObjectSummary;
import com.aliyun.oss.model.OSSObject;
import com.aliyun.oss.model.ObjectMetadata;
import com.aliyun.oss.model.SetBucketLifecycleRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.util.StreamUtils;
import org.springframework.web.client.RestClientException;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ImageTaskStorageTest {
    @TempDir Path temp;

    private void download(QwenImageClient client, String url, byte[] image) {
        doAnswer(call -> {
            call.<OutputStream>getArgument(1).write(image);
            return null;
        }).when(client).download(eq(url), any());
    }

    private void expectPut(OSS oss, byte[] image) {
        doAnswer(call -> {
            assertArrayEquals(image, StreamUtils.copyToByteArray(call.getArgument(2)));
            return null;
        }).when(oss).putObject(anyString(), anyString(), any(InputStream.class), any(ObjectMetadata.class));
    }

    @Test
    void galleryFilesCanBeReadButNeverDeletedFromOssOrUsedAsObjectKeys() throws Exception {
        OSS oss = mock(OSS.class);
        ImageTaskStorage storage = new ImageTaskStorage(new ImageGenerationProperties(), null, oss);
        ImageFile file = new ImageFile();
        file.setObjectKey("gallery/spring/alpine-dawn.webp");
        ImageTaskStorage.StoredImage result = storage.readWithMetadata(file);
        assertEquals("image/webp", result.getContentType());
        assertEquals(result.getContentLength(), result.getResource().contentLength());
        assertThrows(IllegalArgumentException.class, () -> storage.delete(file.getObjectKey()));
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
        download(qwen, downloadedUrl, image);
        expectPut(oss, image);

        ImageTransfer part = new ImageTransfer();
        part.setTaskId(task.getId());
        part.setSourceNo(1);
        part.setFileId(task.getId());
        Path data = temp.resolve("output");
        storage.downloadOutput(part, downloadedUrl, "2026-12-05 00:01:00", data);
        storage.uploadOutput(part, data);
        String key = part.getObjectKey();

        assertEquals("image/2026-12-5/123.png", key);
        ArgumentCaptor<ObjectMetadata> metadata = ArgumentCaptor.forClass(ObjectMetadata.class);
        verify(oss).putObject(eq("image-test"), eq(key), any(InputStream.class), metadata.capture());
        assertEquals("image/png", metadata.getValue().getContentType());
        when(oss.getObjectMetadata("image-test", key)).thenReturn(metadata.getValue());
        assertTrue(storage.hasOutput(part));
        ObjectMetadata headers = new ObjectMetadata();
        headers.setHeader("X-oss-meta-source", part.source());
        headers.setHeader("X-oss-meta-sha256", part.getContentHash());
        when(oss.getObjectMetadata("image-test", key)).thenReturn(headers);
        assertTrue(storage.hasOutput(part));
        part.setSourceNo(2);
        assertThrows(RestClientException.class, () -> storage.hasOutput(part));
        part.setSourceNo(1);
        part.setContentHash("different");
        assertThrows(RestClientException.class, () -> storage.hasOutput(part));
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
        download(qwen, downloadedUrl, image);
        expectPut(oss, image);

        ImageTransfer part = new ImageTransfer();
        part.setTaskId(task.getId());
        part.setSourceNo(1);
        part.setFileId(task.getId());
        Path data = temp.resolve("output");
        storage.downloadOutput(part, downloadedUrl, "2026-12-05 00:01:00", data);
        storage.uploadOutput(part, data);
        String key = part.getObjectKey();

        assertEquals("image/2026-12-5/123.jpg", key);
        ArgumentCaptor<ObjectMetadata> metadata = ArgumentCaptor.forClass(ObjectMetadata.class);
        verify(oss).putObject(eq("image-test"), eq(key), any(InputStream.class), metadata.capture());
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
        String downloadedUrl = "https://example.test/image.bin";
        download(qwen, downloadedUrl, new byte[]{1, 2, 3});

        assertThrows(RestClientException.class, () -> storage.downloadOutput(new ImageTransfer(), downloadedUrl, null, temp.resolve("invalid")));
    }

    @Test
    void onlyTheTaskCoverMayKeepAnotherStorageId() {
        ImageTransfer part = new ImageTransfer();
        part.setTaskId(123L);
        part.setFileId(456L);
        part.setObjectKey("image/2026-12-8/456.png");
        ImageFile first = part.output(7L, 1);
        assertEquals(123L, first.getId());
        assertTrue(ImageTaskStorage.validKey(first));
        first.setId(999L);
        assertFalse(ImageTaskStorage.validKey(first));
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

        storage.delete(task.getObjectKey());
        verify(oss).deleteObject("image-test", task.getObjectKey());

        doThrow(new ClientException("network down")).when(oss).deleteObject(anyString(), anyString());
        assertThrows(ClientException.class, () -> storage.delete(task.getObjectKey()));
    }

    @Test
    void inventoryFollowsPagesAndOnlyAcceptsApplicationKeys() {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.getOss().setBucket("test");
        OSS oss = mock(OSS.class);
        ImageTaskStorage storage = new ImageTaskStorage(properties, null, oss);
        List<String> requests = new ArrayList<>();
        when(oss.listObjectsV2(any(ListObjectsV2Request.class))).thenAnswer(call -> {
            ListObjectsV2Request request = call.getArgument(0);
            requests.add(request.getPrefix() + request.getContinuationToken());
            ListObjectsV2Result page = new ListObjectsV2Result();
            boolean first = requests.size() == 1;
            OSSObjectSummary item = new OSSObjectSummary();
            item.setKey(request.getPrefix() + (first ? "personal/other.png" : "2026-12-1/12.png"));
            item.setETag("tag");
            page.addObjectSummary(item);
            page.setTruncated(first);
            if (first) page.setNextContinuationToken("page2");
            return page;
        });
        List<String> listed = new ArrayList<>();
        storage.inventory((key, etag) -> listed.add(key));
        assertEquals(List.of("image/null", "image/page2", "reference/null"), requests);
        assertEquals(List.of("image/2026-12-1/12.png", "reference/2026-12-1/12.png"), listed);
    }

    @Test
    void cleanupRejectsChangedObjectsAndConflictingUploadReceipts() {
        ImageGenerationProperties properties = new ImageGenerationProperties();
        properties.getOss().setBucket("test");
        OSS oss = mock(OSS.class);
        ImageTaskStorage storage = new ImageTaskStorage(properties, null, oss);
        ImageCleanup item = new ImageCleanup();
        item.setObjectKey("image/2026-12-1/12.png");
        item.setCreatedAt(LocalDateTime.of(2026, 12, 2, 0, 0));
        item.setEtag("tag");
        ObjectMetadata meta = new ObjectMetadata();
        meta.setLastModified(new Date(0));
        meta.setHeader("ETag", "tag");
        when(oss.getObjectMetadata("test", item.getObjectKey())).thenReturn(meta);
        assertTrue(storage.matches(item));
        item.setEtag("other");
        assertFalse(storage.matches(item));
        item.setEtag(null);
        meta.setLastModified(new Date(Long.MAX_VALUE));
        assertFalse(storage.matches(item));
        item.setSource("12-1");
        item.setContentHash("original");
        assertFalse(storage.matches(item));
        meta.addUserMetadata("source", item.getSource());
        meta.addUserMetadata("sha256", "different");
        assertFalse(storage.matches(item));
        meta.addUserMetadata("sha256", item.getContentHash());
        assertTrue(storage.matches(item));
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
