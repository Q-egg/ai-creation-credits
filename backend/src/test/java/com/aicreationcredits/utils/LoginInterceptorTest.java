package com.aicreationcredits.utils;

import com.aicreationcredits.interceptor.LoginInterceptor;
import com.aicreationcredits.interceptor.RefreshTokenInterceptor;
import com.aicreationcredits.controller.user.UserController;
import com.aicreationcredits.controller.admin.AdminActivityController;
import com.aicreationcredits.controller.admin.AdminOperationsController;
import com.aicreationcredits.service.ConsoleSessionService;
import com.aicreationcredits.service.ICreditsService;
import org.springframework.web.method.HandlerMethod;
import com.aicreationcredits.dto.UserDTO;
import com.aicreationcredits.mapper.UserMapper;
import com.aicreationcredits.mapper.ConsoleAccountMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Collections;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class LoginInterceptorTest {
    private final LoginInterceptor interceptor = new LoginInterceptor();

    @AfterEach
    void clearUser() {
        UserHolder.removeUser();
    }

    @Test
    void acceptsAuthenticatedUserAndReturnsCurrentUser() {
        UserDTO user = new UserDTO();
        user.setId(1L);
        user.setNickName("test-user");
        MockHttpServletRequest request = new MockHttpServletRequest();
        UserHolder.saveUser(user);

        assertTrue(interceptor.preHandle(request, new MockHttpServletResponse(), new Object()));
        assertSame(user, UserHolder.getUser());
        assertSame(user, new UserController().me().getData());
    }

    @Test
    void rejectsRequestWithoutLoggedInUser() {
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertFalse(interceptor.preHandle(new MockHttpServletRequest(), response, new Object()));
        assertEquals(401, response.getStatus());
        assertNull(UserHolder.getUser());
    }

    @Test
    void consoleSessionCannotActAsAUserOrLeakToAnotherRequest() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        RefreshTokenInterceptor refresh = new RefreshTokenInterceptor(redis, mock(UserMapper.class), mock(ConsoleAccountMapper.class));
        String token = ConsoleSessionService.PREFIX + "test";
        when(redis.hasKey(ConsoleSessionService.SESSION_KEY + "0:" + token)).thenReturn(true);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("authorization", token);
        MockHttpServletResponse response = new MockHttpServletResponse();
        HandlerMethod admin = new HandlerMethod(new AdminActivityController(mock(ICreditsService.class)), "isActivityAdmin");
        refresh.preHandle(request, response, admin);
        assertTrue(interceptor.preHandle(request, response, admin));
        assertNull(UserHolder.getUser());
        assertFalse(interceptor.preHandle(request, response, new HandlerMethod(new UserController(), "me")));
        assertEquals(401, response.getStatus());
        refresh.afterCompletion(request, response, admin, null);
        assertFalse(UserHolder.isConsoleSession());
        assertFalse(interceptor.preHandle(new MockHttpServletRequest(), new MockHttpServletResponse(), admin));
    }

    @Test
    void managementDataRequiresConsoleSessionEvenWithAValidUserToken() throws Exception {
        HandlerMethod overview = new HandlerMethod(new AdminOperationsController(null, null, null), "overview");
        UserHolder.saveUser(new UserDTO());
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(new MockHttpServletRequest(), response, overview));
        assertEquals(403, response.getStatus());
        UserHolder.removeUser();
        UserHolder.markConsoleSession();
        assertTrue(interceptor.preHandle(new MockHttpServletRequest(), new MockHttpServletResponse(), overview));
    }

    @Test
    void clearsThreadLocalAfterRequestCompletion() throws Exception {
        UserHolder.saveUser(new UserDTO());

        interceptor.afterCompletion(new MockHttpServletRequest(), new MockHttpServletResponse(),
                new Object(), null);

        assertNull(UserHolder.getUser());
    }

    @SuppressWarnings("unchecked")
    @Test
    void asyncHandoverAndFollowingRequestsCannotInheritPreviousIdentity() throws Exception {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        HashOperations<String, Object, Object> hash = mock(HashOperations.class);
        UserMapper userMapper = mock(UserMapper.class);
        RefreshTokenInterceptor refresh = new RefreshTokenInterceptor(redis, userMapper, mock(ConsoleAccountMapper.class));

        UserDTO authenticated = new UserDTO();
        authenticated.setId(7L);
        authenticated.setNickName("async-user");
        Map<Object, Object> session = Map.of("id", "7", "version", "1");
        when(redis.opsForHash()).thenReturn(hash);
        when(hash.entries(anyString())).thenReturn(session);
        when(userMapper.sessionUser(anyLong(), anyLong())).thenReturn(authenticated);

        MockHttpServletRequest authenticatedRequest = new MockHttpServletRequest();
        authenticatedRequest.addHeader("authorization", "token-7");
        assertTrue(refresh.preHandle(authenticatedRequest, new MockHttpServletResponse(), new Object()));
        assertSame(authenticated, UserHolder.getUser());

        // 异步移交后，容器线程不能再保留已认证身份。
        refresh.afterConcurrentHandlingStarted(authenticatedRequest, new MockHttpServletResponse(), new Object());
        assertNull(UserHolder.getUser());

        // 同一线程复用：无令牌请求不能继承线程上残留的身份。
        UserHolder.saveUser(authenticated);
        MockHttpServletRequest noTokenRequest = new MockHttpServletRequest();
        assertTrue(refresh.preHandle(noTokenRequest, new MockHttpServletResponse(), new Object()));
        assertNull(UserHolder.getUser());
        MockHttpServletResponse noTokenResponse = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(noTokenRequest, noTokenResponse, new Object()));
        assertEquals(401, noTokenResponse.getStatus());
        assertNull(UserHolder.getUser());

        // 失效令牌同样不能继承残留身份。
        when(hash.entries(anyString())).thenReturn(Collections.<Object, Object>emptyMap());
        UserHolder.saveUser(authenticated);
        MockHttpServletRequest expiredTokenRequest = new MockHttpServletRequest();
        expiredTokenRequest.addHeader("authorization", "expired-token");
        assertTrue(refresh.preHandle(expiredTokenRequest, new MockHttpServletResponse(), new Object()));
        assertNull(UserHolder.getUser());
        MockHttpServletResponse expiredTokenResponse = new MockHttpServletResponse();
        assertFalse(interceptor.preHandle(expiredTokenRequest, expiredTokenResponse, new Object()));
        assertEquals(401, expiredTokenResponse.getStatus());
        assertNull(UserHolder.getUser());

        // 普通完成后仍清理。
        UserHolder.saveUser(authenticated);
        refresh.afterCompletion(noTokenRequest, new MockHttpServletResponse(), new Object(), null);
        assertNull(UserHolder.getUser());
    }
}
