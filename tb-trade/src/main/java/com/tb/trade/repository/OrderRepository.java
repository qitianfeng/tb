package com.tb.trade.repository;

import com.tb.trade.domain.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface OrderRepository extends JpaRepository<Order, Long> {
    Optional<Order> findByOrderNo(String orderNo);
    boolean existsByOrderNo(String orderNo);
    Page<Order> findByUserId(Long userId, Pageable pageable);
    Page<Order> findByUserIdAndStatus(Long userId, String status, Pageable pageable);
    Page<Order> findByShopId(Long shopId, Pageable pageable);
    Page<Order> findByShopIdAndStatus(Long shopId, String status, Pageable pageable);
    List<Order> findByStatusAndPayDeadlineLessThanEqual(String status, Instant deadline, Pageable pageable);
    List<Order> findByStatusAndShippedAtLessThanEqual(String status, Instant shippedAt, Pageable pageable);
    long countByShopIdAndStatus(Long shopId, String status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE orders SET status = 'PAID', paid_at = :now, updated_at = :now WHERE order_no = :orderNo AND status = 'PENDING_PAYMENT'", nativeQuery = true)
    int casPaid(@Param("orderNo") String orderNo, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE orders SET status = 'CANCELLED', cancelled_at = :now, cancel_reason = 'PAY_TIMEOUT', updated_at = :now WHERE order_no = :orderNo AND status = 'PENDING_PAYMENT'", nativeQuery = true)
    int casTimeoutClose(@Param("orderNo") String orderNo, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE orders SET status = 'SHIPPED', shipped_at = :now, updated_at = :now WHERE order_no = :orderNo AND status = 'PAID'", nativeQuery = true)
    int casShip(@Param("orderNo") String orderNo, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE orders SET status = 'COMPLETED', completed_at = :now, updated_at = :now WHERE order_no = :orderNo AND status = 'SHIPPED'", nativeQuery = true)
    int casConfirm(@Param("orderNo") String orderNo, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE orders SET status = 'REFUNDING', previous_status = :expected, updated_at = :now WHERE order_no = :orderNo AND status = :expected", nativeQuery = true)
    int casApplyRefund(@Param("orderNo") String orderNo, @Param("expected") String expected, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE orders SET status = 'REFUNDED', refunded_at = :now, previous_status = NULL, updated_at = :now WHERE order_no = :orderNo AND status = 'REFUNDING'", nativeQuery = true)
    int casRefundAgree(@Param("orderNo") String orderNo, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE orders SET status = :target, previous_status = NULL, updated_at = :now WHERE order_no = :orderNo AND status = 'REFUNDING'", nativeQuery = true)
    int casRefundReject(@Param("orderNo") String orderNo, @Param("target") String target, @Param("now") Instant now);
}
