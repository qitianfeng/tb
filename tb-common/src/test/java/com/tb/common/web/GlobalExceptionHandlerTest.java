package com.tb.common.web;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.ResponseEntity;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class GlobalExceptionHandlerTest {
    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void mapsAllBizErrorCodesToHttpStatusAndBody() {
        assertBiz(ErrorCode.BAD_REQUEST, 400, 40001);
        assertBiz(ErrorCode.UNAUTHORIZED, 401, 40100);
        assertBiz(ErrorCode.FORBIDDEN, 403, 40300);
        assertBiz(ErrorCode.NOT_FOUND, 404, 40400);
        assertBiz(ErrorCode.STOCK_SHORTAGE, 409, 40901);
        assertBiz(ErrorCode.INVALID_STATE, 409, 40902);
        assertBiz(ErrorCode.SYSTEM_ERROR, 500, 50000);
    }

    private void assertBiz(ErrorCode code, int httpStatus, int bodyCode) {
        ResponseEntity<ApiResponse<Void>> resp = handler.handleBiz(new BizException(code));
        assertEquals(httpStatus, resp.getStatusCode().value());
        assertNotNull(resp.getBody());
        assertEquals(bodyCode, resp.getBody().code());
        assertEquals(code.defaultMessage(), resp.getBody().message());
        assertNull(resp.getBody().data());
    }

    @Test
    void customMessageAndBlankFallback() {
        BizException custom = new BizException(ErrorCode.BAD_REQUEST, "自定义错误");
        assertEquals("自定义错误", custom.getMessage());
        assertEquals(40001, custom.getCode());
        assertEquals(400, custom.getHttpStatus());
        assertEquals(ErrorCode.BAD_REQUEST.defaultMessage(), new BizException(ErrorCode.BAD_REQUEST, "  ").getMessage());
        assertEquals(ErrorCode.BAD_REQUEST.defaultMessage(), new BizException(ErrorCode.BAD_REQUEST, null).getMessage());
    }

    @Test
    void validationAndMalformedInputMapToBadRequest() {
        ResponseEntity<ApiResponse<Void>> r1 = handler.handleValidation(new IllegalArgumentException("x"));
        assertEquals(400, r1.getStatusCode().value());
        assertEquals(40001, r1.getBody().code());
        ResponseEntity<ApiResponse<Void>> r2 = handler.handleBadRequest(new IllegalArgumentException("x"));
        assertEquals(400, r2.getStatusCode().value());
        assertEquals(40001, r2.getBody().code());
    }

    @Test
    void unknownResourceMapsToNotFound() {
        ResponseEntity<ApiResponse<Void>> resp = handler.handleNotFound(
                new NoResourceFoundException(HttpMethod.GET, "/api/nope"));
        assertEquals(404, resp.getStatusCode().value());
        assertEquals(40400, resp.getBody().code());
    }

    @Test
    void unexpectedExceptionHidesDetails() {
        ResponseEntity<ApiResponse<Void>> resp = handler.handleUnexpected(new IllegalStateException("secret-sql-detail"));
        assertEquals(500, resp.getStatusCode().value());
        assertEquals(50000, resp.getBody().code());
        assertEquals(ErrorCode.SYSTEM_ERROR.defaultMessage(), resp.getBody().message());
    }
}
