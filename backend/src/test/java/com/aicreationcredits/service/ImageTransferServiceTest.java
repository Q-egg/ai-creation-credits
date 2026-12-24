package com.aicreationcredits.service;

import com.aicreationcredits.client.ImageTaskStorage;
import com.aicreationcredits.client.QwenImageClient;
import com.aicreationcredits.config.ImageGenerationProperties;
import com.aicreationcredits.entity.ImageTask;
import com.aicreationcredits.entity.ImageTransfer;
import com.aicreationcredits.infra.RedisIdWorker;
import com.aicreationcredits.mapper.ImageTaskMapper;
import com.aicreationcredits.mapper.ImageTransferMapper;
import com.aicreationcredits.mq.ImageTaskSchedule;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.web.client.RestClientException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ImageTransferServiceTest {
    private final ImageTask task = new ImageTask();
    private final ImageTaskMapper tasks = mock(ImageTaskMapper.class);
    private final ImageTransferMapper transfers = mock(ImageTransferMapper.class);
    private final ImageTaskStorage storage = mock(ImageTaskStorage.class);
    private final QwenImageClient client = mock(QwenImageClient.class);
    private final ImageTaskSchedule schedule = mock(ImageTaskSchedule.class);
    private final ImageTaskSettlement settlement = mock(ImageTaskSettlement.class);
    private final RedisIdWorker ids = mock(RedisIdWorker.class);
    private final List<ImageTransfer> parts = new ArrayList<>();
    private final ImageTransferService service = new ImageTransferService(tasks, transfers, new ImageGenerationProperties(),
            ids, storage, client, schedule, settlement, mock(ApplicationEventPublisher.class));
    private JsonNode result;
    private final List<Path> temporary = new ArrayList<>();

    @BeforeEach
    void setUp() throws Exception {
        task.setId(100L);
        task.setUserId(7L);
        task.setProviderTaskId("paid");
        task.setImageCount(4);
        result = new ObjectMapper().readTree("{\"choices\":[{\"image\":\"a\"},{\"image\":\"b\"},"
                + "{\"image\":\"c\"},{\"image\":\"d\"}]}");
        when(client.query("paid")).thenReturn(result);
        when(tasks.startTransfer(any(), anyInt(), anyInt())).thenReturn(1);
        when(ids.nextId(anyString())).thenReturn(101L, 102L, 103L);
        when(transfers.insert(any())).thenAnswer(call -> {
            parts.add(call.getArgument(0));
            return 1;
        });
        when(transfers.save(any(), anyLong())).thenReturn(1);
        when(transfers.list(100L)).thenReturn(parts);
        doAnswer(call -> {
            ImageTransfer part = call.getArgument(0);
            part.setObjectKey("image/2026-12-8/" + part.getFileId() + ".png");
            Path path = call.getArgument(3);
            assertTrue(Files.exists(path));
            temporary.add(path);
            return null;
        }).when(storage).downloadOutput(any(), any(), any(), any());
    }

    @Test
    void retriesOnlyMissingThirdObjectAndReusesConfirmedOnes() throws Exception {
        assertTrue(service.begin(task, 4));
        ImageTransfer third = parts.get(2);
        doThrow(new RestClientException("timeout")).doNothing().when(storage).uploadOutput(eq(third), any());
        service.receive(task, result);
        verifyNoInteractions(settlement);
        assertEquals(ImageTransfer.UPLOADING, third.getStatus());
        third.setNextRetryTime(LocalDateTime.now(ZoneOffset.UTC).minusSeconds(1));
        service.receive(task, null);
        verify(storage).hasOutput(third);
        for (ImageTransfer part : parts) {
            verify(storage, times(part == third ? 2 : 1)).uploadOutput(eq(part), any());
            assertEquals(ImageTransfer.SAVED, part.getStatus());
        }
        assertEquals(5, temporary.size());
        assertTrue(temporary.stream().noneMatch(Files::exists));
        verify(client).query("paid");
        verifyNoMoreInteractions(client);
        verify(settlement).complete(task, parts);
    }

    @Test
    void resumedUploadAndRolledBackSettlementNeverRepeatThePut() throws Exception {
        assertTrue(service.begin(task, 1));
        ImageTransfer part = parts.get(0);
        part.setStatus(ImageTransfer.UPLOADING);
        when(storage.hasOutput(part)).thenReturn(true);
        doThrow(new IllegalStateException("rollback")).doNothing().when(settlement).complete(task, parts);
        assertThrows(IllegalStateException.class, () -> service.receive(task, null));
        service.receive(task, null);
        verify(storage).hasOutput(part);
        verifyNoMoreInteractions(storage, client);
        verify(settlement, times(2)).complete(task, parts);
    }

    @Test
    void losingTheLeaseBeforeUploadStopsAllWrites() throws Exception {
        assertTrue(service.begin(task, 4));
        when(transfers.save(any(), anyLong())).thenReturn(0);
        service.receive(task, result);
        assertFalse(Files.exists(temporary.get(0)));
        verify(storage, never()).uploadOutput(any(), any());
        verifyNoInteractions(settlement);
    }

    @Test
    void missingFirstImagePreservesOrderAndOriginalObjectKey() throws Exception {
        assertTrue(service.begin(task, 3));
        ((ArrayNode) result.get("choices")).remove(3);
        doThrow(new RestClientException("unavailable")).when(storage).downloadOutput(any(), eq("a"), any(), any());
        service.receive(task, result);
        verifyNoInteractions(settlement);
        assertEquals(3, parts.size());
        assertEquals(ImageTransfer.PENDING, parts.get(0).getStatus());
        assertEquals(ImageTransfer.SAVED, parts.get(1).getStatus());
        assertTrue(ImageTaskStorage.validKey(parts.get(1).output(7L, 1)));
        assertEquals("image/2026-12-8/101.png", parts.get(1).output(7L, 1).getObjectKey());
        assertEquals(100L, parts.get(1).output(7L, 1).getId());
        assertEquals(102L, parts.get(2).output(7L, 2).getId());
    }
}
