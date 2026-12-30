package com.tb.trade.controller;

import com.tb.common.security.AuthContext;
import com.tb.common.web.ApiResponse;
import com.tb.common.web.PageResult;
import com.tb.common.web.PageValidator;
import com.tb.trade.service.OrderService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/orders")
public class OrderController {
    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestHeader(value = "Idempotency-Key", required = false) String idemKey,
                                                   @RequestBody OrderService.OrderCreateRequest req) {
        return ApiResponse.ok(orderService.createOrder(AuthContext.userId(), idemKey, req));
    }

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        PageValidator.validate(page, size);
        return ApiResponse.ok(orderService.list(AuthContext.userId(), status, page, size));
    }

    @GetMapping("/{orderNo}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("orderNo") String orderNo) {
        return ApiResponse.ok(orderService.detail(AuthContext.userId(), orderNo));
    }
}
