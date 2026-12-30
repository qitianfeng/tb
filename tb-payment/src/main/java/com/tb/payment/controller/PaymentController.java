package com.tb.payment.controller;

import com.tb.common.security.AuthContext;
import com.tb.common.web.ApiResponse;
import com.tb.payment.service.PaymentService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class PaymentController {
    private final PaymentService paymentService;

    public PaymentController(PaymentService paymentService) {
        this.paymentService = paymentService;
    }

    public record SandboxPayRequest(String result) {}

    @PostMapping("/orders/{orderNo}/payments")
    public ApiResponse<Map<String, Object>> create(@PathVariable("orderNo") String orderNo,
                                                   @RequestBody(required = false) Map<String, Object> body) {
        return ApiResponse.ok(paymentService.createPayment(AuthContext.userId(), orderNo, body));
    }

    @GetMapping("/payments/{paymentNo}")
    public ApiResponse<Map<String, Object>> get(@PathVariable("paymentNo") String paymentNo) {
        return ApiResponse.ok(paymentService.get(AuthContext.userId(), paymentNo));
    }

    @GetMapping("/payments/{paymentNo}/sandbox")
    public ApiResponse<Map<String, Object>> sandbox(@PathVariable("paymentNo") String paymentNo) {
        return ApiResponse.ok(paymentService.sandbox(AuthContext.userId(), paymentNo));
    }

    @PostMapping("/payments/{paymentNo}/sandbox/pay")
    public ApiResponse<Map<String, Object>> sandboxPay(@PathVariable("paymentNo") String paymentNo,
                                                       @RequestBody SandboxPayRequest req) {
        return ApiResponse.ok(paymentService.sandboxPay(AuthContext.userId(), paymentNo, req.result()));
    }
}
