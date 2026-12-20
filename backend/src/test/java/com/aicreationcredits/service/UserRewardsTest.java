package com.aicreationcredits.service;

import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.mapper.CreditClaimMapper;
import com.aicreationcredits.service.impl.UserServiceImpl;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.vo.UserRewardsVO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class UserRewardsTest {
    private final UserServiceImpl service = new UserServiceImpl();
    private final CreditClaimMapper mapper = mock(CreditClaimMapper.class);
    private final ICreditsClaimService credits = mock(ICreditsClaimService.class);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "creditMapper", mapper);
        ReflectionTestUtils.setField(service, "credits", credits);
        UserDTO user = new UserDTO();
        user.setId(7L);
        UserHolder.saveUser(user);
    }

    @AfterEach
    void clearUser() {
        UserHolder.removeUser();
    }

    @Test
    void signLocksBeforeCheckingTheBeijingDateAndOnlyPaysOnce() {
        long date = Long.parseLong(LocalDate.now(ZoneOffset.ofHours(8)).format(DateTimeFormatter.BASIC_ISO_DATE));
        when(mapper.signDates(7, date, date)).thenReturn(List.of()).thenReturn(List.of(date));
        assertTrue(service.sign().getSuccess());
        assertTrue(service.sign().getSuccess());
        InOrder calls = inOrder(mapper, credits);
        calls.verify(mapper).lockAccount(7);
        calls.verify(mapper).signDates(7, date, date);
        calls.verify(credits).grantPoints(7, date, 5, 7);
        calls.verify(mapper).lockAccount(7);
        calls.verify(mapper).signDates(7, date, date);
        calls.verifyNoMoreInteractions();
    }

    @Test
    void registrationAndSignAreIndependent() {
        when(mapper.rewardTypes(7)).thenReturn(List.of(8));
        when(mapper.signDates(eq(7L), anyLong(), anyLong())).thenReturn(List.of());
        UserRewardsVO result = service.rewards().getData();
        assertTrue(result.isRegistrationGranted());
        assertEquals(100, result.getRegistrationPoints());
        assertFalse(result.isSigned());
        verifyNoInteractions(credits);
    }
}
