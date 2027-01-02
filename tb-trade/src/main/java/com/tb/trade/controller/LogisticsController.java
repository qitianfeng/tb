package com.tb.trade.controller;

import com.tb.common.security.AuthContext;
import com.tb.common.web.ApiResponse;
import com.tb.trade.service.LogisticsService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/orders")
public class LogisticsController {
    private final LogisticsService logisticsService;

    public LogisticsController(LogisticsService logisticsService) {
        this.logisticsService = logisticsService;
    }

    @GetMapping("/{orderNo}/logistics")
    public ApiResponse<Map<String, Object>> logistics(@PathVariable("orderNo") String orderNo) {
        return ApiResponse.ok(logisticsService.forBuyer(AuthContext.userId(), orderNo));
    }
}
