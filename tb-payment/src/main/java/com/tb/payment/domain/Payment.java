package com.tb.payment.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "payment")
public class Payment {
    @Id public Long id;
    @Column(name="payment_no", nullable=false, length=32) public String paymentNo;
    @Column(name="order_id", nullable=false) public Long orderId;
    @Column(name="order_no", nullable=false, length=32) public String orderNo;
    @Column(name="amount", nullable=false) public Long amount;
    @Column(name="status", nullable=false, length=16) public String status;
    @Column(name="channel", nullable=false, length=16) public String channel;
    @Column(name="paid_at", columnDefinition="DATETIME(3)") public Instant paidAt;
    @Column(name="closed_at", columnDefinition="DATETIME(3)") public Instant closedAt;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    @Column(name="updated_at", nullable=false, columnDefinition="DATETIME(3)") public Instant updatedAt;
    public Payment() {}
}
