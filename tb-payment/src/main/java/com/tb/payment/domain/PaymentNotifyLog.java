package com.tb.payment.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "payment_notify_log")
public class PaymentNotifyLog {
    @Id public Long id;
    @Column(name="notify_id", nullable=false, length=64) public String notifyId;
    @Column(name="payment_no", nullable=false, length=32) public String paymentNo;
    @Column(name="amount", nullable=false) public Long amount;
    @Column(name="verify_result", nullable=false, length=16) public String verifyResult;
    @Column(name="process_result", nullable=false, length=16) public String processResult;
    @Column(name="attempts", nullable=false) public Integer attempts = 1;
    @Column(name="last_error", length=200) public String lastError;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    @Column(name="updated_at", nullable=false, columnDefinition="DATETIME(3)") public Instant updatedAt;
    public PaymentNotifyLog() {}
}
