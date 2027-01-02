package com.tb.catalog.repository;

import com.tb.catalog.domain.SkuSpec;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SkuSpecRepository extends JpaRepository<SkuSpec, Long> {
    List<SkuSpec> findBySkuIdOrderBySortAscIdAsc(Long skuId);
    void deleteBySkuId(Long skuId);
}
