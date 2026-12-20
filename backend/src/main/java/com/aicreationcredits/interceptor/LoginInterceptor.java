package com.aicreationcredits.interceptor;

import com.aicreationcredits.controller.admin.AdminActivityController;
import com.aicreationcredits.controller.admin.AdminContentController;
import com.aicreationcredits.utils.UserHolder;
import org.springframework.web.method.HandlerMethod;
import org.springframework.lang.Nullable;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;

public class LoginInterceptor implements HandlerInterceptor {


    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler){
        // 独立管理会话没有普通用户 ID，不得用来访问个人数据或执行消费操作。
        if (handler instanceof HandlerMethod) {
            Class<?> controller = ((HandlerMethod) handler).getBeanType();
            if (controller.getPackageName().equals(AdminActivityController.class.getPackageName())) {
                if (UserHolder.isConsoleSession()) return true;
                // 原活动管理员保留活动和内容权限，其余管理接口只允许独立管理会话。
                if (controller != AdminActivityController.class && controller != AdminContentController.class) {
                    response.setStatus(UserHolder.getUser() == null ? 401 : 403);
                    return false;
                }
            }
        }
        if (UserHolder.getUser() == null) {
            response.setStatus(401);
            return false;
        }

        return true;
    }


    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, @Nullable Exception ex) throws Exception {
        UserHolder.removeUser();
    }
}
