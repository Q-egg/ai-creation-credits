package com.hmdp.utils;

import com.hmdp.controller.UserController;
import com.hmdp.dto.UserDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.junit.jupiter.api.Assertions.*;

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
    void clearsThreadLocalAfterRequestCompletion() throws Exception {
        UserHolder.saveUser(new UserDTO());

        interceptor.afterCompletion(new MockHttpServletRequest(), new MockHttpServletResponse(),
                new Object(), null);

        assertNull(UserHolder.getUser());
    }
}
