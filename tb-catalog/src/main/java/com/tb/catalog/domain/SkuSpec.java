package com.tb.catalog.domain;

import jakarta.persistence.*;

@Entity @Table(name = "sku_spec")
public class SkuSpec {
    @Id public Long id;
    @Column(name="sku_id", nullable=false) public Long skuId;
    @Column(name="attribute_id", nullable=false) public Long attributeId;
    @Column(name="spec_value", nullable=false, length=50) public String specValue;
    @Column(name="sort", nullable=false) public Integer sort = 0;
    public SkuSpec() {}
}
