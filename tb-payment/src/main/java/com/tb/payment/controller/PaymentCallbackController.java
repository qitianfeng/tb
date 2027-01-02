package com.tb.payment.controller;

import com.tb.common.web.ApiResponse;
import com.tb.payment.service.PaymentCallbackService;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/payments")
public class PaymentCallbackController {
    private final PaymentCallbackService callbackService;

    public PaymentCallbackController(PaymentCallbackService callbackService) {
        this.callbackService = callbackService;
    }

    public record NotifyRequest(String notifyId, String paymentNo, Long amount, String result) {}

    @PostMapping("/notify")
    public ApiResponse<Void> notify(@RequestHeader(value = "X-Pay-Signature", required = false) String signature,
                                    @RequestHeader(value = "X-Pay-Timestamp", required = false) String timestamp,
                                    @RequestBody NotifyRequest req) {
        callbackService.handle(req.notifyId(), req.paymentNo(), req.amount(), req.result(), timestamp, signature);
        return ApiResponse.ok();
    }
}
