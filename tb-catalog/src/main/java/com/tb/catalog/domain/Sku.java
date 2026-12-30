package com.tb.catalog.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "sku")
public class Sku {
    @Id public Long id;
    @Column(name="spu_id", nullable=false) public Long spuId;
    @Column(name="spec_signature", nullable=false, length=255) public String specSignature;
    @Column(name="price", nullable=false) public Long price;
    @Column(name="stock", nullable=false) public Integer stock;
    @Column(name="locked", nullable=false) public Integer locked = 0;
    @Column(name="sold", nullable=false) public Integer sold = 0;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    @Column(name="updated_at", nullable=false, columnDefinition="DATETIME(3)") public Instant updatedAt;
    public Sku() {}
}
