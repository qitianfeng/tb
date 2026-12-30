package com.tb.refund.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "refund")
public class Refund {
    @Id public Long id;
    @Column(name="refund_no", nullable=false, length=32) public String refundNo;
    @Column(name="order_id", nullable=false) public Long orderId;
    @Column(name="order_no", nullable=false, length=32) public String orderNo;
    @Column(name="shop_id", nullable=false) public Long shopId;
    @Column(name="user_id", nullable=false) public Long userId;
    @Column(name="amount", nullable=false) public Long amount;
    @Column(name="type", nullable=false, length=32) public String type;
    @Column(name="status", nullable=false, length=24) public String status;
    @Column(name="restock_required", nullable=false) public Boolean restockRequired;
    @Column(name="active_key", length=32) public String activeKey;
    @Column(name="previous_status", nullable=false, length=24) public String previousStatus;
    @Column(name="reason", nullable=false, length=200) public String reason;
    @Column(name="deadline", columnDefinition="DATETIME(3)") public Instant deadline;
    @Column(name="handled_by") public Long handledBy;
    @Column(name="handled_at", columnDefinition="DATETIME(3)") public Instant handledAt;
    @Column(name="reject_reason", length=200) public String rejectReason;
    @Column(name="refunded_at", columnDefinition="DATETIME(3)") public Instant refundedAt;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    @Column(name="updated_at", nullable=false, columnDefinition="DATETIME(3)") public Instant updatedAt;
    public Refund() {}
}
