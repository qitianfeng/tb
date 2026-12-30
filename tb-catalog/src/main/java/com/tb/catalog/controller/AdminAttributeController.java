package com.tb.catalog.controller;

import com.tb.catalog.service.AttributeService;
import com.tb.common.web.ApiResponse;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/admin/categories/{categoryId}/attributes")
public class AdminAttributeController {
    private final AttributeService attributeService;

    public AdminAttributeController(AttributeService attributeService) {
        this.attributeService = attributeService;
    }

    @GetMapping
    public ApiResponse<List<Map<String, Object>>> list(@PathVariable("categoryId") String categoryId) {
        return ApiResponse.ok(attributeService.list(AdminCategoryController.parseId(categoryId)));
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> create(@PathVariable("categoryId") String categoryId,
                                                   @RequestBody AttributeService.AttributeRequest req) {
        return ApiResponse.ok(attributeService.create(AdminCategoryController.parseId(categoryId), req));
    }

    @PutMapping("/{attrId}")
    public ApiResponse<Map<String, Object>> update(@PathVariable("categoryId") String categoryId,
                                                   @PathVariable("attrId") String attrId,
                                                   @RequestBody AttributeService.AttributeRequest req) {
        return ApiResponse.ok(attributeService.update(AdminCategoryController.parseId(categoryId),
                AdminCategoryController.parseId(attrId), req));
    }

    @DeleteMapping("/{attrId}")
    public ApiResponse<Void> delete(@PathVariable("categoryId") String categoryId,
                                    @PathVariable("attrId") String attrId) {
        attributeService.delete(AdminCategoryController.parseId(categoryId), AdminCategoryController.parseId(attrId));
        return ApiResponse.ok();
    }
}
