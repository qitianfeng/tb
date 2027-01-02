package com.tb.catalog.controller;

import com.tb.catalog.service.AttributeService;
import com.tb.common.web.ApiResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 商家商品编辑页读取类目属性模板的只读入口。
 * 鉴权矩阵：/api/merchant/** 要求 MERCHANT 且店铺 ACTIVE（见 AuthFilter）。
 */
@RestController
@RequestMapping("/api/merchant/categories/{categoryId}/attributes")
public class MerchantAttributeController {
    private final AttributeService attributeService;

    public MerchantAttributeController(AttributeService attributeService) {
        this.attributeService = attributeService;
    }

    @GetMapping
    public ApiResponse<List<Map<String, Object>>> list(@PathVariable("categoryId") String categoryId) {
        return ApiResponse.ok(attributeService.list(AdminCategoryController.parseId(categoryId)));
    }
}
