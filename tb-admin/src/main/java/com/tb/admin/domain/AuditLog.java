package com.tb.admin.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "audit_log")
public class AuditLog {
    @Id public Long id;
    @Column(name="actor_id", nullable=false) public Long actorId;
    @Column(name="actor_role", nullable=false, length=24) public String actorRole;
    @Column(name="action", nullable=false, length=64) public String action;
    @Column(name="object_type", nullable=false, length=32) public String objectType;
    @Column(name="object_id", nullable=false, length=64) public String objectId;
    @Column(name="result", nullable=false, length=32) public String result;
    @Column(name="detail", columnDefinition="JSON") public String detail;
    @Column(name="trace_id", length=64) public String traceId;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    public AuditLog() {}
}
