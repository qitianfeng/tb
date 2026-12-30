package com.tb.shop.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "shop")
public class Shop {
    @Id
    public Long id;
    @Column(name = "owner_id", nullable = false)
    public Long ownerId;
    @Column(name = "shop_name", nullable = false, length = 30)
    public String shopName;
    @Column(name = "main_category_id", nullable = false)
    public Long mainCategoryId;
    @Column(name = "contact_name", nullable = false, length = 20)
    public String contactName;
    @Column(name = "contact_phone", nullable = false, length = 20)
    public String contactPhone;
    @Column(name = "status", nullable = false, length = 16)
    public String status;
    @Column(name = "shipping_fee", nullable = false)
    public Long shippingFee = 0L;
    @Column(name = "reject_reason", length = 200)
    public String rejectReason;
    @Column(name = "audited_at", columnDefinition = "DATETIME(3)")
    public Instant auditedAt;
    @Column(name = "auditor_id")
    public Long auditorId;
    @Column(name = "created_at", nullable = false, columnDefinition = "DATETIME(3)")
    public Instant createdAt;
    @Column(name = "updated_at", nullable = false, columnDefinition = "DATETIME(3)")
    public Instant updatedAt;

    public Shop() {}
}
