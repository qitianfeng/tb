package com.tb.shop.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "shop_audit_log")
public class ShopAuditLog {
    @Id
    public Long id;
    @Column(name = "shop_id", nullable = false)
    public Long shopId;
    @Column(name = "auditor_id", nullable = false)
    public Long auditorId;
    @Column(name = "approved", nullable = false)
    public Boolean approved;
    @Column(name = "reason", length = 200)
    public String reason;
    @Column(name = "created_at", nullable = false, columnDefinition = "DATETIME(3)")
    public Instant createdAt;

    public ShopAuditLog() {}
}
