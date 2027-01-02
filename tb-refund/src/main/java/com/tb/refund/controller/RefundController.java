package com.tb.refund.controller;

import com.tb.common.security.AuthContext;
import com.tb.common.web.ApiResponse;
import com.tb.common.web.BadRequestException;
import com.tb.refund.service.RefundService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api")
public class RefundController {
    private final RefundService refundService;

    public RefundController(RefundService refundService) {
        this.refundService = refundService;
    }

    @PostMapping("/orders/{orderNo}/refunds")
    public ApiResponse<Map<String, Object>> apply(@PathVariable("orderNo") String orderNo,
                                                  @RequestBody Map<String, Object> body) {
        if (body == null) throw new BadRequestException("请求体不能为空");
        if (body.containsKey("amount")) throw new BadRequestException("退款金额由系统计算，不接受客户端金额");
        Object reason = body.get("reason");
        return ApiResponse.ok(refundService.apply(AuthContext.userId(), orderNo, reason == null ? null : reason.toString()));
    }

    @GetMapping("/orders/{orderNo}/refunds")
    public ApiResponse<Map<String, Object>> list(@PathVariable("orderNo") String orderNo) {
        return ApiResponse.ok(refundService.listByOrder(AuthContext.userId(), orderNo));
    }

    @GetMapping("/refunds/{refundNo}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("refundNo") String refundNo) {
        return ApiResponse.ok(refundService.detail(AuthContext.userId(), AuthContext.roles(), refundNo));
    }
}
