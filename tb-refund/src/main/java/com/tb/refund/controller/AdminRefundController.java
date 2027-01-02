package com.tb.refund.controller;

import com.tb.common.security.AuthContext;
import com.tb.common.web.ApiResponse;
import com.tb.common.web.PageResult;
import com.tb.common.web.PageValidator;
import com.tb.refund.service.RefundService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/admin/refunds")
public class AdminRefundController {
    private final RefundService refundService;

    public AdminRefundController(RefundService refundService) {
        this.refundService = refundService;
    }

    public record ArbitrateRequest(Boolean approved, String reason) {}

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        PageValidator.validate(page, size);
        return ApiResponse.ok(refundService.adminList(status, page, size));
    }

    @PostMapping("/{refundNo}/arbitrate")
    public ApiResponse<Map<String, Object>> arbitrate(@PathVariable("refundNo") String refundNo,
                                                      @RequestBody ArbitrateRequest req) {
        return ApiResponse.ok(refundService.adminArbitrate(AuthContext.userId(), refundNo, req.approved(), req.reason()));
    }
}
