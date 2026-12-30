package com.tb.notification.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "sms_send_log")
public class SmsSendLog {
    @Id public Long id;
    @Column(name="user_id", nullable=false) public Long userId;
    @Column(name="phone_masked", nullable=false, length=20) public String phoneMasked;
    @Column(name="template_code", nullable=false, length=64) public String templateCode;
    @Column(name="params", columnDefinition="JSON") public String params;
    @Column(name="status", nullable=false, length=16) public String status;
    @Column(name="attempts", nullable=false) public Integer attempts = 0;
    @Column(name="last_error", length=200) public String lastError;
    @Column(name="dedup_key", nullable=false, length=64) public String dedupKey;
    @Column(name="biz_no", nullable=false, length=64) public String bizNo;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    @Column(name="updated_at", nullable=false, columnDefinition="DATETIME(3)") public Instant updatedAt;
    public SmsSendLog() {}
}
