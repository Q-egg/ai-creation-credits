package com.aicreationcredits.service;

import com.aicreationcredits.dto.StudioContentDTO;
import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.ContentReactionVO;
import com.aicreationcredits.entity.CreditActivity;
import com.aicreationcredits.mapper.CreditActivityMapper;
import com.aicreationcredits.mapper.StudioContentMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class StudioContentServiceTest {
    private final StudioContentMapper mapper = mock(StudioContentMapper.class);
    private final CreditActivityMapper activities = mock(CreditActivityMapper.class);
    private final ICreditsService credits = mock(ICreditsService.class);
    private final StudioContentService service = new StudioContentService(mapper, activities, credits, mock(AdminLog.class));

    private StudioContentDTO item(String id, String kind) {
        StudioContentDTO item = new StudioContentDTO();
        item.setId(id);
        item.setKind(kind);
        item.setTitle("创作指南");
        item.setBody("描述主体、场景与光线");
        item.setSortOrder(0);
        item.setEnabled(true);
        return item;
    }

    @Test
    void nonAdminCannotListUnpublishedContentOrWrite() {
        assertFalse(service.list(true).getSuccess());
        assertFalse(service.save(null, item(null, "GUIDE")).getSuccess());
        assertFalse(service.save(1L, item("1", "BANNER")).getSuccess());
        assertFalse(service.delete(2L).getSuccess());
        verifyNoInteractions(mapper, activities);
    }

    @Test
    void bannerRequiresAnEnabledTargetAndCannotBeDuplicated() {
        when(credits.isActivityAdmin()).thenReturn(true);
        StudioContentDTO banner = item("1", "BANNER");
        banner.setActivityId("12");
        when(mapper.lock(1L)).thenReturn(banner);
        assertFalse(service.save(null, banner).getSuccess());
        assertFalse(service.save(1L, item("1", "GUIDE")).getSuccess());
        CreditActivity target = new CreditActivity();
        target.setStatus(0);
        when(activities.lockActivity(12, false)).thenReturn(target);
        assertFalse(service.save(1L, banner).getSuccess());
        target.setStatus(1);
        assertTrue(service.save(1L, banner).getSuccess());
        verify(mapper).update(1, banner, null);
    }

    @Test
    void reactionsRequirePublishedWorkAndUseTheCurrentUser() {
        UserDTO user = new UserDTO();
        user.setId(42L);
        UserHolder.saveUser(user);
        try {
            StudioContentDTO work = item("1", "TEMPLATE");
            when(mapper.lock(1L)).thenReturn(work);
            when(mapper.reactions(42L, 1L)).thenReturn(List.of(new ContentReactionVO()));
            assertTrue(service.react(1, "SAVE", true).getSuccess());
            assertTrue(service.react(1, "SAVE", false).getSuccess());
            verify(mapper).react(42, 1, "SAVE");
            verify(mapper).undo(42, 1, "SAVE");
            assertFalse(service.react(1, "ANY", true).getSuccess());
            work.setEnabled(false);
            assertFalse(service.react(1, "LIKE", true).getSuccess());
            when(mapper.lock(2L)).thenReturn(item("2", "GUIDE"));
            assertFalse(service.react(2, "LIKE", true).getSuccess());
            verify(mapper, never()).react(anyLong(), anyLong(), eq("LIKE"));
        } finally {
            UserHolder.removeUser();
        }
    }

    @Test
    void templateCannotUseAClientProvidedUrlOrMalformedImage() {
        when(credits.isActivityAdmin()).thenReturn(true);
        StudioContentDTO template = item(null, "TEMPLATE");
        template.setCategory("风景自然");
        template.setImageUrl("/api/assets/1/image");
        assertFalse(service.save(null, template).getSuccess());
        template.setCoverImage(new byte[]{1, 2, 3});
        assertFalse(service.save(null, template).getSuccess());
        verifyNoInteractions(mapper);
    }

    @Test
    void editingTextKeepsTheExistingTemplateImage() {
        when(credits.isActivityAdmin()).thenReturn(true);
        StudioContentDTO current = item("10", "TEMPLATE");
        current.setImageUrl("/imgs/spring/alpine-dawn.webp");
        when(mapper.lock(10)).thenReturn(current);
        StudioContentDTO changes = item(null, "TEMPLATE");
        changes.setCategory("风景自然");
        assertTrue(service.save(10L, changes).getSuccess());
        verify(mapper).update(10, changes, null);
        changes.setCoverImage(new byte[0]);
        assertFalse(service.save(10L, changes).getSuccess());
    }

    @Test
    void nextBatchWrapsWithoutDuplicatesAndHandlesRetiredCursor() {
        StudioContentDTO a = item("5", "TEMPLATE");
        StudioContentDTO b = item("4", "TEMPLATE");
        StudioContentDTO c = item("7", "TEMPLATE");
        when(mapper.list(false, true)).thenReturn(List.of(a, b, c));
        assertEquals(List.of(c, a, b), service.inspirations("4").getData());
        assertEquals(List.of(a, b, c), service.inspirations("2").getData());
        when(mapper.list(false, true)).thenReturn(List.of());
        assertTrue(service.inspirations(null).getData().isEmpty());
    }
}
