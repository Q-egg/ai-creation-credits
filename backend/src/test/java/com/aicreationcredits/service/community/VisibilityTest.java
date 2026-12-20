package com.aicreationcredits.service.community;

import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.dto.VisibilityDTO;
import com.aicreationcredits.exception.CommunityException;
import com.aicreationcredits.mapper.SocialMapper;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.ProfileVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class VisibilityTest {
    private final SocialMapper mapper = mock(SocialMapper.class);
    private final SocialService social = new SocialService(mapper, null, null, null);
    private final VisibilityDTO rule = new VisibilityDTO();

    @BeforeEach
    void login() {
        UserDTO viewer = new UserDTO();
        viewer.setId(7L);
        UserHolder.saveUser(viewer);
    }

    @AfterEach
    void logout() {
        UserHolder.removeUser();
    }

    @Test
    void friendsIsAnIndependentLevelAndNeverCarriesAnExclusion() {
        rule.setVisibility("FRIENDS");
        rule.setExcluded(List.of(8L));
        social.validateVisibility(rule, List.of(8L));
        assertTrue(rule.getExcluded().isEmpty());
        verifyNoInteractions(mapper);
    }

    @Test
    void mayKeepAnUnfollowedPersonButMayOnlyAddCurrentFans() {
        rule.setVisibility("EXCEPT");
        rule.setExcluded(List.of(8L, 9L));
        ProfileVO added = new ProfileVO();
        added.setId(9L);
        when(mapper.selected(7, List.of(9L))).thenReturn(List.of(added));
        assertThrows(CommunityException.class, () -> social.validateVisibility(rule, List.of(8L)));
        added.setFollowsMe(true);
        social.validateVisibility(rule, List.of(8L));
        assertEquals(List.of(8L,9L),rule.getExcluded());
    }
}
