package com.tb.shop.repository;

import com.tb.shop.domain.ShopAuditLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ShopAuditLogRepository extends JpaRepository<ShopAuditLog, Long> {
    List<ShopAuditLog> findByShopIdOrderByCreatedAtDescIdDesc(Long shopId);
    long countByShopId(Long shopId);
}
