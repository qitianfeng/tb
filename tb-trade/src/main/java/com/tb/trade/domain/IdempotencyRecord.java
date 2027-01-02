package com.tb.trade.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "idempotency_record")
public class IdempotencyRecord {
    @Id public Long id;
    @Column(name="user_id", nullable=false) public Long userId;
    @Column(name="idem_key", nullable=false, length=64) public String idemKey;
    @Column(name="request_digest", nullable=false, length=64) public String requestDigest;
    @Column(name="status", nullable=false, length=16) public String status;
    @Column(name="response_snapshot", columnDefinition="JSON") public String responseSnapshot;
    @Column(name="expire_at", nullable=false, columnDefinition="DATETIME(3)") public Instant expireAt;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    @Column(name="updated_at", nullable=false, columnDefinition="DATETIME(3)") public Instant updatedAt;
    public IdempotencyRecord() {}
}
