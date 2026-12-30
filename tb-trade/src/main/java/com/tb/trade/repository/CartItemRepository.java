package com.tb.trade.repository;

import com.tb.trade.domain.CartItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CartItemRepository extends JpaRepository<CartItem, Long> {
    List<CartItem> findByUserIdOrderByUpdatedAtDescIdDesc(Long userId);
    Optional<CartItem> findByUserIdAndSkuId(Long userId, Long skuId);
    Optional<CartItem> findByIdAndUserId(Long id, Long userId);
    long countByUserId(Long userId);
}
