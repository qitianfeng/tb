package com.tb.catalog.repository;

import com.tb.catalog.domain.CategoryAttribute;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CategoryAttributeRepository extends JpaRepository<CategoryAttribute, Long> {
    List<CategoryAttribute> findByCategoryIdOrderBySortAscIdAsc(Long categoryId);
    Optional<CategoryAttribute> findByIdAndCategoryId(Long id, Long categoryId);
    boolean existsByCategoryIdAndName(Long categoryId, String name);
    Optional<CategoryAttribute> findByCategoryIdAndName(Long categoryId, String name);
}
