package com.tb.shop.repository;

import com.tb.shop.domain.Shop;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;

public interface ShopRepository extends JpaRepository<Shop, Long> {
    Optional<Shop> findByOwnerId(Long ownerId);
    boolean existsByShopName(String shopName);
    boolean existsByOwnerId(Long ownerId);
    Page<Shop> findByStatus(String status, Pageable pageable);
    long countByStatus(String status);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE shop SET status = 'ACTIVE', reject_reason = NULL, audited_at = :now, auditor_id = :auditorId, updated_at = :now WHERE id = :id AND status = 'PENDING_REVIEW'", nativeQuery = true)
    int approve(@Param("id") long id, @Param("auditorId") long auditorId, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE shop SET status = 'REJECTED', reject_reason = :reason, audited_at = :now, auditor_id = :auditorId, updated_at = :now WHERE id = :id AND status = 'PENDING_REVIEW'", nativeQuery = true)
    int reject(@Param("id") long id, @Param("auditorId") long auditorId, @Param("reason") String reason, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE shop SET shop_name = :shopName, main_category_id = :categoryId, contact_name = :contactName, contact_phone = :contactPhone, status = 'PENDING_REVIEW', reject_reason = NULL, updated_at = :now WHERE id = :id AND status = 'REJECTED'", nativeQuery = true)
    int resubmit(@Param("id") long id, @Param("shopName") String shopName, @Param("categoryId") long categoryId,
                 @Param("contactName") String contactName, @Param("contactPhone") String contactPhone, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE shop SET shipping_fee = :fee, updated_at = :now WHERE id = :id AND status = 'ACTIVE'", nativeQuery = true)
    int updateShippingFee(@Param("id") long id, @Param("fee") long fee, @Param("now") Instant now);
}
