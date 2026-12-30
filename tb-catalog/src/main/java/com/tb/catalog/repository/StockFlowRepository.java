package com.tb.catalog.repository;

import com.tb.catalog.domain.StockFlow;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface StockFlowRepository extends JpaRepository<StockFlow, Long> {
    boolean existsBySourceNoAndSkuIdAndChangeType(String sourceNo, Long skuId, String changeType);
    List<StockFlow> findBySourceNo(String sourceNo);
}
