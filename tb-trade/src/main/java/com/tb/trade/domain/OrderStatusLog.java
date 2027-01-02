package com.tb.trade.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "order_status_log")
public class OrderStatusLog {
    @Id public Long id;
    @Column(name="order_id", nullable=false) public Long orderId;
    @Column(name="order_no", nullable=false, length=32) public String orderNo;
    @Column(name="from_status", length=24) public String fromStatus;
    @Column(name="to_status", nullable=false, length=24) public String toStatus;
    @Column(name="action", nullable=false, length=32) public String action;
    @Column(name="actor_type", nullable=false, length=16) public String actorType;
    @Column(name="actor_id", nullable=false) public Long actorId;
    @Column(name="remark", length=200) public String remark;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    public OrderStatusLog() {}
}
