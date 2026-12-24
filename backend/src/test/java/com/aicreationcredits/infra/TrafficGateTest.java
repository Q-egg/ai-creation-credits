package com.aicreationcredits.infra;

import com.aicreationcredits.config.TrafficProtection;
import com.aicreationcredits.exception.WebExceptionAdvice;
import com.aicreationcredits.interceptor.TrafficInterceptor;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class TrafficGateTest {
    @Test
    void limitsConcurrencyAndCanRollbackRuleChanges() {
        TrafficProtection traffic = new TrafficProtection(new ObjectMapper());
        traffic.initialize();
        traffic.apply(Map.of("images.concurrency", 1));
        TrafficGate gate = traffic.getImages();
        TrafficGate.Permit first = gate.tryEnter();
        assertNotNull(first);
        assertNull(gate.tryEnter());
        first.finish(false);
        traffic.apply(Map.of());
        first = gate.tryEnter();
        TrafficGate.Permit second = gate.tryEnter();
        assertNotNull(second);
        second.finish(false);
        first.finish(false);
    }

    @Test
    void failureOpensCircuitAndSuccessfulProbeRestoresIt() throws Exception {
        TrafficProtection traffic = new TrafficProtection(new ObjectMapper());
        traffic.initialize();
        traffic.apply(Map.of("score.failures", 2, "score.cooldown", 1));
        TrafficGate gate = traffic.getScore();
        gate.tryEnter().finish(true);
        gate.tryEnter().finish(true);
        assertTrue(gate.isOpen());
        assertNull(gate.tryEnter());
        Thread.sleep(1100);
        TrafficGate.Permit probe = gate.tryEnter();
        assertNotNull(probe);
        assertNull(gate.tryEnter());
        probe.finish(false);
        assertFalse(gate.isOpen());
        gate.tryEnter().finish(false);
    }

    @Test
    void aDependencyFailureOpensOnlyOneRouteAndLeavesReadsAvailable() throws Exception {
        ObjectMapper json = new ObjectMapper();
        TrafficProtection traffic = new TrafficProtection(json);
        traffic.getClaims().setFailuresToOpen(1);
        traffic.initialize();
        TrafficInterceptor guard = new TrafficInterceptor(traffic.getClaims(), json);
        MockHttpServletRequest request = new MockHttpServletRequest("POST","/credits/activities/5/claims");
        MockHttpServletResponse response = new MockHttpServletResponse();
        assertTrue(guard.preHandle(request, response, this));
        assertFalse(new WebExceptionAdvice().handleDependency(
                new DataAccessResourceFailureException("test outage"), request).getSuccess());
        guard.afterCompletion(request, response, this, null);
        assertFalse(guard.preHandle(new MockHttpServletRequest("POST", request.getRequestURI()), response, this));
        assertFalse(json.readTree(response.getContentAsByteArray()).path("success").asBoolean(true));
        assertTrue(guard.preHandle(new MockHttpServletRequest("GET","/image-tasks"), response, this));
        traffic.getImages().tryEnter().finish(false);
    }
}
