package com.tb.common.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ApiResponseTest {
    @Test
    void successAndFailureShape() {
        ApiResponse<String> ok = ApiResponse.ok("x");
        assertEquals(0, ok.code());
        assertEquals("success", ok.message());
        assertEquals("x", ok.data());
        ApiResponse<Void> fail = ApiResponse.fail(40001, "参数错误");
        assertEquals(40001, fail.code());
        assertNull(fail.data());
    }

    @Test
    void pageResultShape() throws Exception {
        PageResult<String> page = PageResult.of(List.of("a"), 1, 1, 20);
        String json = new ObjectMapper().writeValueAsString(page);
        assertTrue(json.contains("\"list\":[\"a\"]"));
        assertTrue(json.contains("\"total\":1"));
        assertTrue(json.contains("\"page\":1"));
        assertTrue(json.contains("\"size\":20"));
    }

    @Test
    void pageValidation() {
        assertDoesNotThrow(() -> PageValidator.validate(1, 20));
        assertThrows(BadRequestException.class, () -> PageValidator.validate(0, 20));
        assertThrows(BadRequestException.class, () -> PageValidator.validate(1, 101));
    }
}
