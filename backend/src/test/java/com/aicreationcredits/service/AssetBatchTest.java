package com.aicreationcredits.service;

import com.aicreationcredits.dto.AssetBatchDTO;
import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.entity.ImageFile;
import com.aicreationcredits.mapper.ImageFileMapper;
import com.aicreationcredits.mapper.ImageTaskMapper;
import com.aicreationcredits.service.impl.AssetServiceImpl;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.ImageDownloadVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class AssetBatchTest {
    private final AssetServiceImpl service = new AssetServiceImpl();
    private final ImageFileMapper mapper = mock(ImageFileMapper.class);
    private final ImageTaskMapper tasks = mock(ImageTaskMapper.class);
    private final ImageFileService files = mock(ImageFileService.class);
    private final AssetBatchDTO batch = new AssetBatchDTO();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "imageFileMapper", mapper);
        ReflectionTestUtils.setField(service, "taskMapper", tasks);
        ReflectionTestUtils.setField(service, "imageFileService", files);
        UserDTO user = new UserDTO();
        user.setId(7L);
        UserHolder.saveUser(user);
        batch.setAssetIds(List.of("31", "32"));
    }

    @AfterEach
    void clearUser() {
        UserHolder.removeUser();
    }

    @Test
    void rejectsTheWholeSelectionWhenOneItemIsMissing() {
        batch.setAction("TRASH");
        when(mapper.batchOutputs(7, List.of(31L, 32L), false, true)).thenReturn(List.of(new ImageFile()));
        assertFalse(service.updateAssets(batch).getSuccess());
        verify(mapper).batchOutputs(7, List.of(31L, 32L), false, true);
        verifyNoMoreInteractions(mapper);
        assertNull(service.downloadAssets(batch.getAssetIds()));
        verifyNoInteractions(files);
    }

    @Test
    void cannotAddToAnotherUsersProjectOrPassDuplicateIds() {
        batch.setAction("ADD");
        batch.setProjectId("5");
        when(tasks.lockActiveProject(7, 5)).thenReturn(null);
        assertFalse(service.updateAssets(batch).getSuccess());
        verify(tasks).lockActiveProject(7, 5);
        batch.setAction("FAVORITE");
        batch.setAssetIds(List.of("31", "031"));
        assertFalse(service.updateAssets(batch).getSuccess());
        verifyNoInteractions(mapper);
    }

    @Test
    void onePublishedAssetPreventsBothTrashAndPurgeOfTheSelection() {
        List<Long> ids = List.of(31L, 32L);
        when(mapper.batchOutputs(eq(7L), eq(ids), anyBoolean(), eq(true)))
                .thenReturn(List.of(new ImageFile(), new ImageFile()));
        when(mapper.hasPublishedOutput(ids)).thenReturn(true);
        for (String action : List.of("TRASH", "PURGE")) {
            batch.setAction(action);
            assertFalse(service.updateAssets(batch).getSuccess());
            verify(mapper, never()).updateLibrary(7, ids, action, null);
        }
        verify(mapper, never()).unlinkAssets(ids);
        verifyNoInteractions(files);
    }

    @Test
    void purgeRequiresTheEntireBatchToBeInTrashAndUnreferenced() {
        batch.setAction("PURGE");
        List<Long> ids = List.of(31L, 32L);
        when(mapper.batchOutputs(7, ids, true, true)).thenReturn(List.of(new ImageFile(), new ImageFile()));
        when(mapper.hasProtectedOutput(ids)).thenReturn(true, false);
        assertFalse(service.updateAssets(batch).getSuccess());
        verify(mapper, never()).unlinkAssets(ids);
        verify(mapper, never()).updateLibrary(7, ids, "PURGE", null);
        assertTrue(service.updateAssets(batch).getSuccess());
        verify(mapper).unlinkAssets(ids);
        verify(mapper).updateLibrary(7, ids, "PURGE", null);
    }

    @Test
    void zipContainsTheActualContentOfBothOutputs() throws Exception {
        ImageFile one = new ImageFile();
        one.setId(31L);
        ImageFile two = new ImageFile();
        two.setId(32L);
        when(mapper.batchOutputs(7, List.of(31L, 32L), false, false)).thenReturn(List.of(one, two));
        for (ImageFile file : List.of(one, two)) {
            byte[] data = {file.getId().byteValue()};
            when(files.readStoredImage(file)).thenReturn(new ImageDownloadVO(new ByteArrayResource(data),
                    1, "image/png", file.getId() + ".png"));
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        service.downloadAssets(batch.getAssetIds()).writeTo(bytes);
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            for (int id : List.of(31, 32)) {
                assertEquals(id + ".png", zip.getNextEntry().getName());
                assertEquals(id, zip.read());
            }
            assertNull(zip.getNextEntry());
        }
    }
}
