package com.tb.trade.controller;

import com.tb.common.security.AuthContext;
import com.tb.common.web.ApiResponse;
import com.tb.common.web.PageResult;
import com.tb.common.web.PageValidator;
import com.tb.trade.service.LogisticsService;
import com.tb.trade.service.ShipService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/merchant/orders")
public class MerchantOrderController {
    private final ShipService shipService;
    private final LogisticsService logisticsService;

    public MerchantOrderController(ShipService shipService, LogisticsService logisticsService) {
        this.shipService = shipService;
        this.logisticsService = logisticsService;
    }

    public record ShipRequest(String logisticsCompany, String trackingNo) {}

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        PageValidator.validate(page, size);
        return ApiResponse.ok(shipService.merchantList(AuthContext.userId(), status, page, size));
    }

    @GetMapping("/{orderNo}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("orderNo") String orderNo) {
        return ApiResponse.ok(shipService.merchantDetail(AuthContext.userId(), orderNo));
    }

    @PostMapping("/{orderNo}/ship")
    public ApiResponse<Map<String, Object>> ship(@PathVariable("orderNo") String orderNo,
                                                 @RequestBody ShipRequest req) {
        return ApiResponse.ok(shipService.ship(AuthContext.userId(), orderNo, req.logisticsCompany(), req.trackingNo()));
    }

    @GetMapping("/{orderNo}/logistics")
    public ApiResponse<Map<String, Object>> logistics(@PathVariable("orderNo") String orderNo) {
        return ApiResponse.ok(logisticsService.forMerchant(AuthContext.userId(), orderNo));
    }
}
