package com.tb.trade.repository;

import com.tb.trade.domain.OrderItem;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OrderItemRepository extends JpaRepository<OrderItem, Long> {
    List<OrderItem> findByOrderIdOrderByIdAsc(Long orderId);
    List<OrderItem> findByOrderNoOrderByIdAsc(String orderNo);
    long countByOrderId(Long orderId);
}
