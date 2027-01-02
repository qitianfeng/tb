package com.tb.payment.repository;

import com.tb.payment.domain.PaymentNotifyLog;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PaymentNotifyLogRepository extends JpaRepository<PaymentNotifyLog, Long> {
    Optional<PaymentNotifyLog> findByNotifyId(String notifyId);
}
