package com.aicreationcredits.interceptor;

import com.aicreationcredits.common.Result;
import com.aicreationcredits.infra.TrafficGate;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.web.servlet.HandlerInterceptor;

import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;

@RequiredArgsConstructor
public class TrafficInterceptor implements HandlerInterceptor {
    private static final String PERMIT = TrafficInterceptor.class.getName() + ".permit";
    private static final String FAILED = TrafficInterceptor.class.getName() + ".failed";

    private final TrafficGate gate;
    private final ObjectMapper json;
    private final TrafficGate broker;

    public TrafficInterceptor(TrafficGate gate, ObjectMapper json) {
        this(gate, json, null);
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws IOException {
        if (!"POST".equals(request.getMethod())) {
            return true;
        }
        boolean unavailable = broker != null && broker.isOpen();
        TrafficGate.Permit permit = unavailable ? null : gate.tryEnter();
        if (permit == null) {
            response.setContentType("application/json;charset=UTF-8");
            json.writeValue(response.getOutputStream(), Result.fail(unavailable || gate.isOpen()
                    ? "服务暂不可用，请稍后重试" : "请求过于频繁，请稍后重试"));
            return false;
        }
        request.setAttribute(PERMIT, permit);
        return true;
    }

    public static boolean dependencyFailed(HttpServletRequest request) {
        if (request.getAttribute(PERMIT) == null) return false;
        request.setAttribute(FAILED, true);
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        TrafficGate.Permit permit = (TrafficGate.Permit) request.getAttribute(PERMIT);
        if (permit != null) {
            permit.finish(Boolean.TRUE.equals(request.getAttribute(FAILED)));
        }
    }
}
