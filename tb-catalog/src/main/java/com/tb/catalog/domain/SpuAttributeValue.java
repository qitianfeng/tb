package com.tb.catalog.domain;

import jakarta.persistence.*;

@Entity @Table(name = "spu_attribute_value")
public class SpuAttributeValue {
    @Id public Long id;
    @Column(name="spu_id", nullable=false) public Long spuId;
    @Column(name="attribute_id", nullable=false) public Long attributeId;
    @Column(name="attribute_name", nullable=false, length=30) public String attributeName;
    @Column(name="value_text", nullable=false, length=200) public String valueText;
    public SpuAttributeValue() {}
}
