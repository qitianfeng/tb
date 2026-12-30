package com.tb.catalog.controller;

import com.tb.catalog.service.ProductService;
import com.tb.common.security.AuthContext;
import com.tb.common.web.ApiResponse;
import com.tb.common.web.PageResult;
import com.tb.common.web.PageValidator;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/merchant/products")
public class MerchantProductController {
    private final ProductService productService;

    public MerchantProductController(ProductService productService) {
        this.productService = productService;
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestBody ProductService.ProductRequest req) {
        return ApiResponse.ok(productService.create(AuthContext.userId(), req));
    }

    @PutMapping("/{spuId}")
    public ApiResponse<Map<String, Object>> update(@PathVariable("spuId") String spuId,
                                                   @RequestBody ProductService.ProductRequest req) {
        return ApiResponse.ok(productService.update(AuthContext.userId(), AdminCategoryController.parseId(spuId), req));
    }

    @GetMapping("/{spuId}")
    public ApiResponse<Map<String, Object>> detail(@PathVariable("spuId") String spuId) {
        return ApiResponse.ok(productService.merchantDetail(AuthContext.userId(), AdminCategoryController.parseId(spuId)));
    }

    @GetMapping
    public ApiResponse<PageResult<Map<String, Object>>> list(@RequestParam(required = false) String status,
                                                             @RequestParam(defaultValue = "1") int page,
                                                             @RequestParam(defaultValue = "20") int size) {
        PageValidator.validate(page, size);
        return ApiResponse.ok(productService.merchantList(AuthContext.userId(), status, page, size));
    }

    @PostMapping("/{spuId}/on-sale")
    public ApiResponse<Map<String, Object>> onSale(@PathVariable("spuId") String spuId) {
        return ApiResponse.ok(productService.onSale(AuthContext.userId(), AdminCategoryController.parseId(spuId)));
    }

    @PostMapping("/{spuId}/off-sale")
    public ApiResponse<Map<String, Object>> offSale(@PathVariable("spuId") String spuId) {
        return ApiResponse.ok(productService.offSale(AuthContext.userId(), AdminCategoryController.parseId(spuId)));
    }
}
