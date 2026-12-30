package com.tb.catalog.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "category")
public class Category {
    @Id public Long id;
    @Column(name="parent_id") public Long parentId;
    @Column(name="code", nullable=false, length=32) public String code;
    @Column(name="name", nullable=false, length=30) public String name;
    @Column(name="level", nullable=false) public Integer level;
    @Column(name="sort", nullable=false) public Integer sort = 0;
    @Column(name="status", nullable=false, length=16) public String status;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    @Column(name="updated_at", nullable=false, columnDefinition="DATETIME(3)") public Instant updatedAt;
    public Category() {}
}
