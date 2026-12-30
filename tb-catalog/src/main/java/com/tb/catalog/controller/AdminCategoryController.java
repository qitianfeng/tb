package com.tb.catalog.controller;

import com.tb.catalog.service.CategoryService;
import com.tb.common.web.ApiResponse;
import com.tb.common.web.BadRequestException;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/admin/categories")
public class AdminCategoryController {
    private final CategoryService categoryService;

    public AdminCategoryController(CategoryService categoryService) {
        this.categoryService = categoryService;
    }

    @GetMapping
    public ApiResponse<Map<String, Object>> list(@RequestParam(required = false) String status) {
        return ApiResponse.ok(categoryService.adminList(status));
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> create(@RequestBody CategoryService.CategoryRequest req) {
        return ApiResponse.ok(categoryService.create(req));
    }

    @PutMapping("/{id}")
    public ApiResponse<Map<String, Object>> update(@PathVariable("id") String id,
                                                   @RequestBody CategoryService.CategoryRequest req) {
        return ApiResponse.ok(categoryService.update(parseId(id), req));
    }

    @PostMapping("/{id}/status")
    public ApiResponse<Map<String, Object>> status(@PathVariable("id") String id,
                                                   @RequestBody CategoryService.StatusRequest req) {
        return ApiResponse.ok(categoryService.updateStatus(parseId(id), req.enabled()));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@PathVariable("id") String id) {
        categoryService.delete(parseId(id));
        return ApiResponse.ok();
    }

    static long parseId(String id) {
        try {
            long v = Long.parseLong(id);
            if (v <= 0) throw new NumberFormatException();
            return v;
        } catch (Exception e) {
            throw new BadRequestException("ID格式不正确");
        }
    }
}
