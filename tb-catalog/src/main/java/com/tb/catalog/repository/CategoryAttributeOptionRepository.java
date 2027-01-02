package com.tb.catalog.repository;

import com.tb.catalog.domain.CategoryAttributeOption;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface CategoryAttributeOptionRepository extends JpaRepository<CategoryAttributeOption, Long> {
    List<CategoryAttributeOption> findByAttributeIdOrderBySortAscIdAsc(Long attributeId);
    void deleteByAttributeId(Long attributeId);
}
