package com.aicreationcredits.service;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.mapper.ConsoleAccountMapper;
import com.aicreationcredits.mapper.ConsoleAccountMapper.Account;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

@Service
public class ConsoleSessionService {
    public static final String PREFIX = "console.";
    public static final String SESSION_KEY = "console:session:";
    private static final String TICKET_KEY = "console:ticket:";
    private static final String ATTEMPTS = "console:login:attempts";

    private final StringRedisTemplate redis;
    private final byte[] initialHash;
    private final ConsoleAccountMapper accounts;
    private final AdminLog log;

    public ConsoleSessionService(StringRedisTemplate redis, ConsoleAccountMapper accounts, AdminLog log,
            @Value("${ai-creation-credits.console-password-hash:}") String encoded) {
        this.redis = redis;
        this.accounts = accounts;
        this.log = log;
        this.initialHash = Base64.getDecoder().decode(encoded);
    }

    public Result<String> login(String account, String password) {
        Account current = accounts.account();
        byte[] passwordHash = hash(current);
        if (passwordHash.length != 48) return Result.fail("管理端未配置登录凭据");
        if (!"admin".equals(account) || password == null || password.isBlank() || password.length() > 128) {
            return Result.fail("账号或密码错误");
        }
        String error = verify(password, passwordHash);
        if (error != null) return Result.fail(error);
        String ticket = UUID.randomUUID().toString();
        redis.opsForValue().set(TICKET_KEY + current.getVersion() + ":" + ticket, account, 60, TimeUnit.SECONDS);
        return Result.ok(ticket);
    }

    public Result<String> redeem(String ticket) {
        // DEL 的返回值同时完成有效性检查和一次性消费。
        long version = accounts.version();
        if (ticket == null || !Boolean.TRUE.equals(redis.delete(TICKET_KEY + version + ":" + ticket))) {
            return Result.fail("登录凭证已过期或已使用，请重新登录");
        }
        String token = PREFIX + UUID.randomUUID();
        redis.opsForValue().set(SESSION_KEY + version + ":" + token, "admin", 8, TimeUnit.HOURS);
        log.record("登录管理端", "admin", "");
        return Result.ok(token);
    }

    private byte[] hash(Account current) {
        return current.getPasswordHash() == null ? initialHash : Base64.getDecoder().decode(current.getPasswordHash());
    }

    private byte[] derive(String password, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, 600000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("无法校验管理端凭据", e);
        } finally {
            spec.clearPassword();
        }
    }

    private String verify(String password, byte[] hash) {
        Long count = redis.opsForValue().increment(ATTEMPTS);
        if (Long.valueOf(1).equals(count)) redis.expire(ATTEMPTS, 60, TimeUnit.SECONDS);
        if (count == null || count > 5) return "登录尝试过多，请一分钟后再试";
        if (password == null || password.length() > 128 || hash.length != 48 ||
                !MessageDigest.isEqual(derive(password, Arrays.copyOf(hash, 16)), Arrays.copyOfRange(hash, 16, 48))) {
            return "账号或密码错误";
        }
        redis.delete(ATTEMPTS);
        return null;
    }

    @Transactional
    public Result<Void> changePassword(String oldPassword, String password) {
        if (password == null || password.isBlank() || password.length() < 6 || password.length() > 128
                || password.equals(oldPassword)) return Result.fail("请设置与原密码不同的 6–128 位新密码");
        Account current = accounts.account();
        String error = verify(oldPassword, hash(current));
        if (error != null) return Result.fail(error);
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        byte[] encoded = Arrays.copyOf(salt, 48);
        System.arraycopy(derive(password, salt), 0, encoded, salt.length, 32);
        if (accounts.change(Base64.getEncoder().encodeToString(encoded), current.getVersion()) != 1) {
            return Result.fail("密码已变更，请重新登录");
        }
        log.record("修改管理密码", "admin", "已撤销全部管理会话");
        return Result.ok();
    }

    public Result<Void> logout(String token) {
        if (token != null && token.startsWith(PREFIX)
                && Boolean.TRUE.equals(redis.delete(SESSION_KEY + accounts.version() + ":" + token))) {
            log.record("退出管理端", "admin", "");
        }
        return Result.ok();
    }
}
