package com.tb.trade.controller;

import com.tb.common.security.AuthContext;
import com.tb.common.web.ApiResponse;
import com.tb.trade.service.ConfirmService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/orders")
public class OrderConfirmController {
    private final ConfirmService confirmService;

    public OrderConfirmController(ConfirmService confirmService) {
        this.confirmService = confirmService;
    }

    @PostMapping("/{orderNo}/confirm")
    public ApiResponse<Map<String, Object>> confirm(@PathVariable("orderNo") String orderNo) {
        return ApiResponse.ok(confirmService.confirm(AuthContext.userId(), orderNo));
    }
}
