package com.tb.common.web;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ErrorCodeTest {
    @Test
    void lookupByCode() {
        assertEquals(ErrorCode.SUCCESS, ErrorCode.of(0));
        assertEquals(ErrorCode.BAD_REQUEST, ErrorCode.of(40001));
        assertEquals(ErrorCode.UNAUTHORIZED, ErrorCode.of(40100));
        assertEquals(ErrorCode.FORBIDDEN, ErrorCode.of(40300));
        assertEquals(ErrorCode.NOT_FOUND, ErrorCode.of(40400));
        assertEquals(ErrorCode.STOCK_SHORTAGE, ErrorCode.of(40901));
        assertEquals(ErrorCode.INVALID_STATE, ErrorCode.of(40902));
        assertEquals(ErrorCode.SYSTEM_ERROR, ErrorCode.of(50000));
        assertNull(ErrorCode.of(99999));
    }

    @Test
    void httpStatusesMatchContract() {
        assertEquals(200, ErrorCode.SUCCESS.httpStatus());
        assertEquals(400, ErrorCode.BAD_REQUEST.httpStatus());
        assertEquals(401, ErrorCode.UNAUTHORIZED.httpStatus());
        assertEquals(403, ErrorCode.FORBIDDEN.httpStatus());
        assertEquals(404, ErrorCode.NOT_FOUND.httpStatus());
        assertEquals(409, ErrorCode.STOCK_SHORTAGE.httpStatus());
        assertEquals(409, ErrorCode.INVALID_STATE.httpStatus());
        assertEquals(500, ErrorCode.SYSTEM_ERROR.httpStatus());
    }
}
