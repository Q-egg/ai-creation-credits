package com.aicreationcredits.service;

import org.junit.jupiter.api.Test;
import com.aicreationcredits.mapper.ConsoleAccountMapper;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.util.Base64;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class ConsoleSessionServiceTest {
    private final ConsoleAccountMapper accounts = mock(ConsoleAccountMapper.class);
    private final AdminLog log = mock(AdminLog.class);

    ConsoleSessionServiceTest() {
        when(accounts.account()).thenReturn(new ConsoleAccountMapper.Account());
    }

    @Test
    @SuppressWarnings("unchecked")
    void oldTicketsAreInvalidAfterPasswordChanges() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        when(accounts.version()).thenReturn(2L);
        when(redis.delete("console:ticket:1:old")).thenReturn(true);
        ConsoleSessionService sessions = new ConsoleSessionService(redis, accounts, log, "");
        assertFalse(sessions.redeem("old").getSuccess());
        verify(redis).delete("console:ticket:2:old");
        verifyNoInteractions(log);
    }

    @Test
    void missingConfigDisablesConsoleLogin() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ConsoleSessionService sessions = new ConsoleSessionService(redis, accounts, log, "");
        assertFalse(sessions.login("admin", "test-only").getSuccess());
        verifyNoInteractions(redis);
    }

    @Test
    @SuppressWarnings("unchecked")
    void onlyTheFirstExchangeIssuesAnIndependentSession() throws Exception {
        byte[] saved = new byte[48];
        PBEKeySpec spec = new PBEKeySpec("test-only".toCharArray(), new byte[16], 600000, 256);
        byte[] hash = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        System.arraycopy(hash, 0, saved, 16, hash.length);
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        ValueOperations<String, String> values = mock(ValueOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(values.increment("console:login:attempts")).thenReturn(1L, 2L);
        ConsoleSessionService sessions = new ConsoleSessionService(redis, accounts, log, Base64.getEncoder().encodeToString(saved));
        assertFalse(sessions.login("other", "test-only").getSuccess());
        assertFalse(sessions.login("admin", "incorrect").getSuccess());
        String ticket = sessions.login("admin", "test-only").getData();
        assertNotNull(ticket);
        verify(values).set("console:ticket:0:" + ticket, "admin", 60, TimeUnit.SECONDS);
        when(redis.delete("console:ticket:0:" + ticket)).thenReturn(true, false);
        String token = sessions.redeem(ticket).getData();
        assertTrue(token.startsWith(ConsoleSessionService.PREFIX));
        assertFalse(sessions.redeem(ticket).getSuccess());
        verify(values).set(ConsoleSessionService.SESSION_KEY + "0:" + token, "admin", 8, TimeUnit.HOURS);
        sessions.logout(token);
        verify(redis).delete(ConsoleSessionService.SESSION_KEY + "0:" + token);
    }
}
