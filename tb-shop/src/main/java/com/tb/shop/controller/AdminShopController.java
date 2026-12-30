package com.tb.shop.controller;

import com.tb.common.security.AuthContext;
import com.tb.common.web.ApiResponse;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.PageResult;
import com.tb.common.web.PageValidator;
import com.tb.shop.service.ShopService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.Set;

@RestController
@RequestMapping("/api/admin/shops")
public class AdminShopController {
    private static final Set<String> STATUSES = Set.of("PENDING_REVIEW", "ACTIVE", "REJECTED");
    private final ShopService shopService;

    public AdminShopController(ShopService shopService) {
        this.shopService = shopService;
    }

    public record AuditRequest(Boolean approved, String reason) {}

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        PageValidator.validate(page, size);
        if (status != null && !status.isBlank() && !STATUSES.contains(status)) {
            throw new BadRequestException("店铺状态参数非法");
        }
        return ApiResponse.ok(shopService.adminList(status, page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("id") String id) {
        return ApiResponse.ok(shopService.adminDetail(parseId(id)));
    }

    @PostMapping("/{id}/audit")
    public ApiResponse<Map<String, Object>> audit(@PathVariable("id") String id, @RequestBody AuditRequest req) {
        return ApiResponse.ok(shopService.audit(AuthContext.userId(), parseId(id), req.approved(), req.reason()));
    }

    private long parseId(String id) {
        try {
            return Long.parseLong(id);
        } catch (Exception e) {
            throw new BadRequestException("店铺ID格式不正确");
        }
    }
}
