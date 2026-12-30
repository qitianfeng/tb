package com.tb.trade.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "logistics")
public class Logistics {
    @Id public Long id;
    @Column(name="order_id", nullable=false) public Long orderId;
    @Column(name="order_no", nullable=false, length=32) public String orderNo;
    @Column(name="shop_id", nullable=false) public Long shopId;
    @Column(name="company", nullable=false, length=32) public String company;
    @Column(name="tracking_no", nullable=false, length=64) public String trackingNo;
    @Column(name="shipped_at", nullable=false, columnDefinition="DATETIME(3)") public Instant shippedAt;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    public Logistics() {}
}
