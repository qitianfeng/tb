package com.tb.catalog.repository;

import com.tb.catalog.domain.Category;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface CategoryRepository extends JpaRepository<Category, Long> {
    Optional<Category> findByCode(String code);
    boolean existsByCode(String code);
    boolean existsByParentId(Long parentId);
    List<Category> findByStatusOrderBySortAscIdAsc(String status);
    List<Category> findAllByOrderByLevelAscSortAscIdAsc();
    List<Category> findByStatusOrderByLevelAscSortAscIdAsc(String status);
    List<Category> findByParentId(Long parentId);
}
