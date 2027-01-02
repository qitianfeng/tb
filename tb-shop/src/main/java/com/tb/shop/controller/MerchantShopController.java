package com.tb.shop.controller;

import com.tb.common.security.AuthContext;
import com.tb.common.web.ApiResponse;
import com.tb.shop.service.ShopService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/merchant/shops")
public class MerchantShopController {
    private final ShopService shopService;

    public MerchantShopController(ShopService shopService) {
        this.shopService = shopService;
    }

    public record ShopApplyRequest(@NotBlank String shopName, @NotBlank String mainCategoryId,
                                   @NotBlank String contactName, @NotBlank String contactPhone) {}
    public record ShippingFeeRequest(Long shippingFee) {}

    @PostMapping
    public ApiResponse<Map<String, Object>> apply(@Valid @RequestBody ShopApplyRequest req) {
        return ApiResponse.ok(shopService.apply(AuthContext.userId(),
                new ShopService.ShopApplyRequest(req.shopName(), req.mainCategoryId(), req.contactName(), req.contactPhone())));
    }

    @GetMapping("/mine")
    public ApiResponse<Map<String, Object>> mine() {
        return ApiResponse.ok(shopService.mine(AuthContext.userId()));
    }

    @PutMapping("/mine")
    public ApiResponse<Map<String, Object>> resubmit(@Valid @RequestBody ShopApplyRequest req) {
        return ApiResponse.ok(shopService.resubmit(AuthContext.userId(),
                new ShopService.ShopApplyRequest(req.shopName(), req.mainCategoryId(), req.contactName(), req.contactPhone())));
    }

    @PutMapping("/mine/shipping")
    public ApiResponse<Map<String, Object>> shipping(@RequestBody ShippingFeeRequest req) {
        return ApiResponse.ok(shopService.updateShipping(AuthContext.userId(), req.shippingFee()));
    }
}
