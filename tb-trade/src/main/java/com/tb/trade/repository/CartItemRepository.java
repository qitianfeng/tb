package com.tb.trade.repository;

import com.tb.trade.domain.CartItem;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface CartItemRepository extends JpaRepository<CartItem, Long> {
    List<CartItem> findByUserIdOrderByUpdatedAtDescIdDesc(Long userId);
    Optional<CartItem> findByUserIdAndSkuId(Long userId, Long skuId);
    Optional<CartItem> findByIdAndUserId(Long id, Long userId);
    long countByUserId(Long userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM CartItem c WHERE c.id = :id")
    Optional<CartItem> lockById(@Param("id") Long id);
}
