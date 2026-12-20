package com.aicreationcredits.infra;

import com.aicreationcredits.config.TrafficProtection;
import com.aicreationcredits.exception.WebExceptionAdvice;
import com.aicreationcredits.interceptor.TrafficInterceptor;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class TrafficGateTest {
    private final AtomicLong now = new AtomicLong();

    @Test
    void limitsInFlightWithoutConsumingAnotherTokenAndRefillsAtTheConfiguredRate() {
        TrafficGate gate = new TrafficGate(2, 1, now::get);
        TrafficGate.Permit first = gate.tryEnter();
        assertNull(gate.tryEnter());
        first.finish(false);
        gate.tryEnter().finish(false);
        assertNull(gate.tryEnter());
        now.set(TimeUnit.MILLISECONDS.toNanos(499));
        assertNull(gate.tryEnter());
        now.set(TimeUnit.MILLISECONDS.toNanos(500));
        gate.tryEnter().finish(false);
        assertNull(gate.tryEnter());
    }

    @Test
    void anOldSuccessCannotCloseTheCircuitAndOnlyOneProbeCanEnter() {
        TrafficGate gate = new TrafficGate(20, 5, now::get);
        gate.setFailuresToOpen(2);
        TrafficGate.Permit delayed = gate.tryEnter();
        gate.tryEnter().finish(true);
        gate.tryEnter().finish(true);
        delayed.finish(false);
        assertTrue(gate.isOpen());
        assertNull(gate.tryEnter());
        now.addAndGet(TimeUnit.SECONDS.toNanos(10));
        TrafficGate.Permit firstProbe = gate.tryEnter();
        assertNull(gate.tryEnter());
        firstProbe.finish(true);
        assertTrue(gate.isOpen());
        now.addAndGet(TimeUnit.SECONDS.toNanos(10));
        gate.tryEnter().finish(false);
        assertFalse(gate.isOpen());
        assertNotNull(gate.tryEnter());
    }

    @Test
    void aDependencyFailureOpensOnlyOneRouteAndLeavesReadsAvailable() throws Exception {
        ObjectMapper json = new ObjectMapper();
        TrafficProtection traffic = new TrafficProtection(json);
        traffic.getClaims().setFailuresToOpen(1);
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
        assertNotNull(traffic.getImages().tryEnter());
    }
}
