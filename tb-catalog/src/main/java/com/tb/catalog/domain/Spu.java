package com.tb.catalog.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "spu")
public class Spu {
    @Id public Long id;
    @Column(name="shop_id", nullable=false) public Long shopId;
    @Column(name="category_id", nullable=false) public Long categoryId;
    @Column(name="title", nullable=false, length=120) public String title;
    @Column(name="images", nullable=false, columnDefinition="JSON") public String images;
    @Column(name="status", nullable=false, length=16) public String status;
    @Column(name="sold_count", nullable=false) public Integer soldCount = 0;
    @Column(name="on_sale_at", columnDefinition="DATETIME(3)") public Instant onSaleAt;
    @Column(name="off_sale_at", columnDefinition="DATETIME(3)") public Instant offSaleAt;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    @Column(name="updated_at", nullable=false, columnDefinition="DATETIME(3)") public Instant updatedAt;
    public Spu() {}
}
