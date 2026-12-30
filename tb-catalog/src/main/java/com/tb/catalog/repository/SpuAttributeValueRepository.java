package com.tb.catalog.repository;

import com.tb.catalog.domain.SpuAttributeValue;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface SpuAttributeValueRepository extends JpaRepository<SpuAttributeValue, Long> {
    List<SpuAttributeValue> findBySpuId(Long spuId);
    void deleteBySpuId(Long spuId);
}
