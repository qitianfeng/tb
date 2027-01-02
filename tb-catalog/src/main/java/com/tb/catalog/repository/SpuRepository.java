package com.tb.catalog.repository;

import com.tb.catalog.domain.Spu;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface SpuRepository extends JpaRepository<Spu, Long> {
    List<Spu> findByShopIdOrderByUpdatedAtDescIdDesc(Long shopId);
    Page<Spu> findByShopId(Long shopId, Pageable pageable);
    Page<Spu> findByShopIdAndStatus(Long shopId, String status, Pageable pageable);
    long countByCategoryId(Long categoryId);
    long countByCategoryIdIn(List<Long> categoryIds);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE spu SET status = 'ON_SALE', on_sale_at = :now, updated_at = :now WHERE id = :id AND status IN ('DRAFT','OFF_SALE')", nativeQuery = true)
    int onSale(@Param("id") long id, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE spu SET status = 'OFF_SALE', off_sale_at = :now, updated_at = :now WHERE id = :id AND status = 'ON_SALE'", nativeQuery = true)
    int offSale(@Param("id") long id, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE spu SET sold_count = sold_count + :qty, updated_at = :now WHERE id = :id", nativeQuery = true)
    int incrementSoldCount(@Param("id") long id, @Param("qty") int qty, @Param("now") Instant now);
}
