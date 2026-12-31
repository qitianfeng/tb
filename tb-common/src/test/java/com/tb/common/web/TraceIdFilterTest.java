package com.tb.common.web;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TraceIdFilterTest {
    private final TraceIdFilter filter = new TraceIdFilter();

    @Test
    void acceptsValidIncomingTraceIdAndClearsMdcAfterChain() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/products");
        request.addHeader(TraceIdFilter.HEADER, "trace-1234abcd");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> during = new AtomicReference<>();
        filter.doFilter(request, response, (req, res) -> during.set(MDC.get(TraceIdFilter.MDC_KEY)));
        assertEquals("trace-1234abcd", during.get());
        assertEquals("trace-1234abcd", response.getHeader(TraceIdFilter.HEADER));
        assertNull(MDC.get(TraceIdFilter.MDC_KEY));
    }

    @Test
    void replacesInvalidOrMissingTraceIdWithUuid() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/products");
        request.addHeader(TraceIdFilter.HEADER, "bad id with spaces");
        MockHttpServletResponse response = new MockHttpServletResponse();
        AtomicReference<String> during = new AtomicReference<>();
        filter.doFilter(request, response, (req, res) -> during.set(MDC.get(TraceIdFilter.MDC_KEY)));
        String traceId = response.getHeader(TraceIdFilter.HEADER);
        assertNotNull(traceId);
        assertTrue(traceId.matches("^[0-9a-f-]{36}$"));
        assertEquals(traceId, during.get());
        assertNull(MDC.get(TraceIdFilter.MDC_KEY));
    }

    @Test
    void clearsMdcEvenWhenChainThrows() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/products");
        MockHttpServletResponse response = new MockHttpServletResponse();
        try {
            filter.doFilter(request, response, (req, res) -> {
                throw new IllegalStateException("boom");
            });
        } catch (Exception ignored) {
        }
        assertNull(MDC.get(TraceIdFilter.MDC_KEY));
    }
}
