package com.tb.trade.repository;

import com.tb.trade.domain.Logistics;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface LogisticsRepository extends JpaRepository<Logistics, Long> {
    Optional<Logistics> findByOrderId(Long orderId);
    Optional<Logistics> findByOrderNo(String orderNo);
    boolean existsByTrackingNo(String trackingNo);
}
