package com.tb.catalog.controller;

import com.tb.catalog.service.ProductDetailService;
import com.tb.common.web.ApiResponse;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/products")
public class ProductDetailController {
    private final ProductDetailService productDetailService;

    public ProductDetailController(ProductDetailService productDetailService) {
        this.productDetailService = productDetailService;
    }

    @GetMapping("/{spuId}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("spuId") String spuId) {
        return ApiResponse.ok(productDetailService.detail(spuId));
    }

    @GetMapping("/{spuId}/skus")
    public ApiResponse<Map<String, Object>> sku(@PathVariable("spuId") String spuId,
                                                @RequestParam(required = false) String specs) {
        return ApiResponse.ok(productDetailService.skuBySpecs(spuId, specs));
    }
}
