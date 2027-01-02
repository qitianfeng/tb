package com.tb.refund.repository;

import com.tb.refund.domain.Refund;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface RefundRepository extends JpaRepository<Refund, Long> {
    Optional<Refund> findByRefundNo(String refundNo);
    List<Refund> findByOrderNoOrderByCreatedAtDescIdDesc(String orderNo);
    List<Refund> findByOrderIdOrderByCreatedAtDescIdDesc(Long orderId);
    Page<Refund> findByShopId(Long shopId, Pageable pageable);
    Page<Refund> findByShopIdAndStatus(Long shopId, String status, Pageable pageable);
    Page<Refund> findByStatus(String status, Pageable pageable);
    List<Refund> findByStatusAndDeadlineLessThanEqual(String status, Instant deadline, Pageable pageable);
    Optional<Refund> findByOrderIdAndType(Long orderId, String type);
    boolean existsByOrderIdAndStatusIn(Long orderId, List<String> statuses);
    long countByStatus(String status);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Refund r WHERE r.refundNo = :refundNo")
    Optional<Refund> lockByRefundNo(@Param("refundNo") String refundNo);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE refund SET status = 'ARBITRATING', updated_at = :now WHERE refund_no = :refundNo AND status = 'PENDING_MERCHANT'", nativeQuery = true)
    int casTransferArbitrating(@Param("refundNo") String refundNo, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE refund SET status = 'REFUNDED', refunded_at = :now, handled_by = :handlerId, handled_at = :now, active_key = NULL, updated_at = :now WHERE refund_no = :refundNo AND status = :expected", nativeQuery = true)
    int casAgree(@Param("refundNo") String refundNo, @Param("expected") String expected, @Param("handlerId") long handlerId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE refund SET status = 'REJECTED', reject_reason = :reason, handled_by = :handlerId, handled_at = :now, active_key = NULL, updated_at = :now WHERE refund_no = :refundNo AND status = :expected", nativeQuery = true)
    int casReject(@Param("refundNo") String refundNo, @Param("expected") String expected, @Param("handlerId") long handlerId, @Param("reason") String reason, @Param("now") Instant now);
}
