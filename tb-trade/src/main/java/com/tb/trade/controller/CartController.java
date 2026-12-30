package com.tb.trade.controller;

import com.tb.common.security.AuthContext;
import com.tb.common.web.ApiResponse;
import com.tb.trade.service.CartService;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/cart")
public class CartController {
    private final CartService cartService;

    public CartController(CartService cartService) {
        this.cartService = cartService;
    }

    @GetMapping
    public ApiResponse<Map<String, Object>> list() {
        return ApiResponse.ok(cartService.list(AuthContext.userId()));
    }

    @PostMapping
    public ApiResponse<Map<String, Object>> add(@RequestBody CartService.CartAddRequest req) {
        return ApiResponse.ok(cartService.add(AuthContext.userId(), req));
    }

    @PutMapping("/selection")
    public ApiResponse<Map<String, Object>> selection(@RequestBody CartService.CartSelectionRequest req) {
        return ApiResponse.ok(cartService.selection(AuthContext.userId(), req));
    }

    @PutMapping("/{cartItemId}")
    public ApiResponse<Map<String, Object>> update(@PathVariable("cartItemId") String cartItemId,
                                                   @RequestBody CartService.CartUpdateRequest req) {
        return ApiResponse.ok(cartService.update(AuthContext.userId(), cartItemId, req));
    }

    @DeleteMapping("/{cartItemId}")
    public ApiResponse<Void> delete(@PathVariable("cartItemId") String cartItemId) {
        cartService.delete(AuthContext.userId(), cartItemId);
        return ApiResponse.ok();
    }
}
