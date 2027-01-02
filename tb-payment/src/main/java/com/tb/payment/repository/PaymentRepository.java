package com.tb.payment.repository;

import com.tb.payment.domain.Payment;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<Payment, Long> {
    Optional<Payment> findByPaymentNo(String paymentNo);
    Optional<Payment> findByOrderId(Long orderId);
    Optional<Payment> findByOrderNo(String orderNo);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.paymentNo = :paymentNo")
    Optional<Payment> lockByPaymentNo(@Param("paymentNo") String paymentNo);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.orderNo = :orderNo")
    Optional<Payment> lockByOrderNo(@Param("orderNo") String orderNo);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE payment SET status = 'CLOSED', closed_at = :now, updated_at = :now WHERE order_no = :orderNo AND status = 'INIT'", nativeQuery = true)
    int closeInit(@Param("orderNo") String orderNo, @Param("now") Instant now);
}
