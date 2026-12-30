package com.tb.trade.repository;

import com.tb.trade.domain.IdempotencyRecord;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface IdempotencyRepository extends JpaRepository<IdempotencyRecord, Long> {
    Optional<IdempotencyRecord> findByUserIdAndIdemKey(Long userId, String idemKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM IdempotencyRecord r WHERE r.userId = :userId AND r.idemKey = :idemKey")
    Optional<IdempotencyRecord> lockByUserIdAndIdemKey(@Param("userId") long userId, @Param("idemKey") String idemKey);

    @Modifying
    @Query(value = "INSERT IGNORE INTO idempotency_record (id, user_id, idem_key, request_digest, status, response_snapshot, expire_at, created_at, updated_at) VALUES (:id, :userId, :idemKey, :digest, 'PROCESSING', NULL, :expireAt, :now, :now)", nativeQuery = true)
    int insertIgnore(@Param("id") long id, @Param("userId") long userId, @Param("idemKey") String idemKey,
                     @Param("digest") String digest, @Param("expireAt") Instant expireAt, @Param("now") Instant now);

    @Modifying
    @Query(value = "DELETE FROM idempotency_record WHERE expire_at < :cutoff", nativeQuery = true)
    int deleteExpired(@Param("cutoff") Instant cutoff);
}
