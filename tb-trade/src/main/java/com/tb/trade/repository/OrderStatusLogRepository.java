package com.tb.trade.repository;

import com.tb.trade.domain.OrderStatusLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OrderStatusLogRepository extends JpaRepository<OrderStatusLog, Long> {
    List<OrderStatusLog> findByOrderNoOrderByCreatedAtAscIdAsc(String orderNo);
}
