package com.tb.catalog.controller;

import com.tb.catalog.service.SearchService;
import com.tb.common.web.ApiResponse;
import com.tb.common.web.PageResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

@RestController
@RequestMapping("/api/products")
public class ProductSearchController {
    private final SearchService searchService;

    public ProductSearchController(SearchService searchService) {
        this.searchService = searchService;
    }

    @GetMapping("/search")
    public ApiResponse<PageResult<Map<String, Object>>> search(@RequestParam(required = false) String keyword,
                                                               @RequestParam(required = false) String categoryId,
                                                               @RequestParam(required = false) String sort,
                                                               @RequestParam(defaultValue = "1") int page,
                                                               @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(searchService.search(keyword, categoryId, sort, page, size));
    }
}
