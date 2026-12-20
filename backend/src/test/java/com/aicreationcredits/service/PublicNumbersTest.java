package com.aicreationcredits.service;

import com.aicreationcredits.mapper.UserMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DuplicateKeyException;

import java.util.List;

import static org.mockito.Mockito.*;

class PublicNumbersTest {
    private final UserMapper users = mock(UserMapper.class);

    @Test
    void retriesCollisionsAndOnlyFillsUnnumberedAccounts() {
        when(users.missingNumbers()).thenReturn(List.of(1L)).thenReturn(List.of(2L)).thenReturn(List.of());
        doThrow(new DuplicateKeyException("public_no")).doNothing().when(users).assignNumber(eq(1L), anyInt());
        PublicNumbers numbers = new PublicNumbers(users);
        numbers.run(null);
        numbers.run(null);
        verify(users, times(2)).assignNumber(eq(1L), intThat(n -> n >= 100_000_000 && n <= 999_999_999));
        verify(users).assignNumber(eq(2L), intThat(n -> n >= 100_000_000 && n <= 999_999_999));
        verify(users, times(4)).missingNumbers();
        verifyNoMoreInteractions(users);
    }
}
