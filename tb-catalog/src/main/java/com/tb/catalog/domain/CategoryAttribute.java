package com.tb.catalog.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "category_attribute")
public class CategoryAttribute {
    @Id public Long id;
    @Column(name="category_id", nullable=false) public Long categoryId;
    @Column(name="name", nullable=false, length=30) public String name;
    @Column(name="type", nullable=false, length=16) public String type;
    @Column(name="required", nullable=false) public Boolean required = false;
    @Column(name="spec", nullable=false) public Boolean spec = false;
    @Column(name="sort", nullable=false) public Integer sort = 0;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    @Column(name="updated_at", nullable=false, columnDefinition="DATETIME(3)") public Instant updatedAt;
    public CategoryAttribute() {}
}
