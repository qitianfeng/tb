package com.tb.refund.controller;

import com.tb.common.security.AuthContext;
import com.tb.common.web.ApiResponse;
import com.tb.common.web.PageResult;
import com.tb.common.web.PageValidator;
import com.tb.refund.service.RefundService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/merchant/refunds")
public class MerchantRefundController {
    private final RefundService refundService;

    public MerchantRefundController(RefundService refundService) {
        this.refundService = refundService;
    }

    public record RejectRequest(String reason) {}

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        PageValidator.validate(page, size);
        return ApiResponse.ok(refundService.merchantList(AuthContext.userId(), status, page, size));
    }

    @PostMapping("/{refundNo}/agree")
    public ApiResponse<Map<String, Object>> agree(@PathVariable("refundNo") String refundNo) {
        return ApiResponse.ok(refundService.merchantAgree(AuthContext.userId(), refundNo));
    }

    @PostMapping("/{refundNo}/reject")
    public ApiResponse<Map<String, Object>> reject(@PathVariable("refundNo") String refundNo,
                                                   @RequestBody RejectRequest req) {
        return ApiResponse.ok(refundService.merchantReject(AuthContext.userId(), refundNo, req.reason()));
    }
}
