package com.tb.app.demo;

import com.tb.common.web.ApiResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@ConditionalOnProperty(name = "tb.demo.enabled", havingValue = "true")
public class SecurityDemoController {
    @GetMapping("/api/merchant/ping")
    public ApiResponse<Map<String, Object>> merchantPing() {
        return ApiResponse.ok(Map.of("pong", "merchant"));
    }

    @GetMapping("/api/admin/ping")
    public ApiResponse<Map<String, Object>> adminPing() {
        return ApiResponse.ok(Map.of("pong", "admin"));
    }
}
