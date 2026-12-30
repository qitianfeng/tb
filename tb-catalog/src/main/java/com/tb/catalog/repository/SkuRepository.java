package com.tb.catalog.repository;

import com.tb.catalog.domain.Sku;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

public interface SkuRepository extends JpaRepository<Sku, Long> {
    List<Sku> findBySpuId(Long spuId);
    List<Sku> findBySpuIdOrderByIdAsc(Long spuId);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE sku SET locked = locked + :qty, updated_at = :now WHERE id = :skuId AND stock - locked - sold >= :qty", nativeQuery = true)
    int reserve(@Param("skuId") long skuId, @Param("qty") int qty, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE sku SET locked = locked - :qty, sold = sold + :qty, updated_at = :now WHERE id = :skuId AND locked >= :qty", nativeQuery = true)
    int confirmSale(@Param("skuId") long skuId, @Param("qty") int qty, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE sku SET locked = locked - :qty, updated_at = :now WHERE id = :skuId AND locked >= :qty", nativeQuery = true)
    int release(@Param("skuId") long skuId, @Param("qty") int qty, @Param("now") Instant now);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = "UPDATE sku SET sold = sold - :qty, updated_at = :now WHERE id = :skuId AND sold >= :qty", nativeQuery = true)
    int restock(@Param("skuId") long skuId, @Param("qty") int qty, @Param("now") Instant now);
}
