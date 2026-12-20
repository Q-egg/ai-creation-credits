package com.aicreationcredits.interceptor;

import com.aicreationcredits.constants.RedisConstants;
import com.aicreationcredits.utils.UserHolder;
import com.aicreationcredits.mapper.UserMapper;
import com.aicreationcredits.mapper.ConsoleAccountMapper;
import com.aicreationcredits.service.ConsoleSessionService;
import cn.hutool.core.util.StrUtil;
import com.aicreationcredits.dto.UserDTO;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.lang.Nullable;
import org.springframework.web.servlet.AsyncHandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.util.Map;
import java.util.concurrent.TimeUnit;

public class RefreshTokenInterceptor implements AsyncHandlerInterceptor {

    private final StringRedisTemplate stringRedisTemplate;
    private final UserMapper userMapper;
    private final ConsoleAccountMapper consoleAccounts;

    public RefreshTokenInterceptor(StringRedisTemplate stringRedisTemplate, UserMapper userMapper, ConsoleAccountMapper consoleAccounts) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.userMapper = userMapper;
        this.consoleAccounts = consoleAccounts;
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler){
        // 同一线程可能被复用，入口先清理避免继承上一个请求的身份。
        UserHolder.removeUser();

        String token = request.getHeader("authorization");
        if (StrUtil.isBlank(token)) {
            return true;
        }

        if (token.startsWith(ConsoleSessionService.PREFIX)) {
            if (Boolean.TRUE.equals(stringRedisTemplate.hasKey(ConsoleSessionService.SESSION_KEY + consoleAccounts.version() + ":" + token))) {
                UserHolder.markConsoleSession();
            }
            return true;
        }

        String key = RedisConstants.LOGIN_USER_KEY + token;
        Map<Object, Object> session = stringRedisTemplate.opsForHash().entries(key);
        if (session.isEmpty()) {
            return true;
        }

        // 升级前签发的会话没有版本号，仅允许在首次重置之前使用。
        long userId = Long.parseLong((String) session.get("id"));
        long version = Long.parseLong((String) session.getOrDefault("version", "0"));
        UserDTO user = userMapper.sessionUser(userId, version);
        if (user == null) {
            stringRedisTemplate.delete(key);
            return true;
        }

        stringRedisTemplate.expire(key, RedisConstants.LOGIN_USER_TTL, TimeUnit.MINUTES);
        UserHolder.saveUser(user);
        return true;
    }

    @Override
    public void afterConcurrentHandlingStarted(HttpServletRequest request, HttpServletResponse response, Object handler) {
        // 异步移交后容器线程归还线程池，不能把当前身份留在线程上。
        UserHolder.removeUser();
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, @Nullable Exception ex) throws Exception {
        UserHolder.removeUser();
    }
}
