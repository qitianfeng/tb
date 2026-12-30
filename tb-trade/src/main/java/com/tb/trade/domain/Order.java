package com.tb.trade.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "orders")
public class Order {
    @Id public Long id;
    @Column(name="order_no", nullable=false, length=32) public String orderNo;
    @Column(name="user_id", nullable=false) public Long userId;
    @Column(name="shop_id", nullable=false) public Long shopId;
    @Column(name="status", nullable=false, length=24) public String status;
    @Column(name="previous_status", length=24) public String previousStatus;
    @Column(name="item_amount", nullable=false) public Long itemAmount;
    @Column(name="shipping_fee", nullable=false) public Long shippingFee;
    @Column(name="pay_amount", nullable=false) public Long payAmount;
    @Column(name="pay_deadline", nullable=false, columnDefinition="DATETIME(3)") public Instant payDeadline;
    @Column(name="paid_at", columnDefinition="DATETIME(3)") public Instant paidAt;
    @Column(name="shipped_at", columnDefinition="DATETIME(3)") public Instant shippedAt;
    @Column(name="completed_at", columnDefinition="DATETIME(3)") public Instant completedAt;
    @Column(name="cancelled_at", columnDefinition="DATETIME(3)") public Instant cancelledAt;
    @Column(name="refunded_at", columnDefinition="DATETIME(3)") public Instant refundedAt;
    @Column(name="cancel_reason", length=64) public String cancelReason;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    @Column(name="updated_at", nullable=false, columnDefinition="DATETIME(3)") public Instant updatedAt;
    public Order() {}
}
