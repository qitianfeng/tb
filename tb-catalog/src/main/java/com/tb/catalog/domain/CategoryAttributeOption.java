package com.tb.catalog.domain;

import jakarta.persistence.*;

@Entity @Table(name = "category_attribute_option")
public class CategoryAttributeOption {
    @Id public Long id;
    @Column(name="attribute_id", nullable=false) public Long attributeId;
    @Column(name="value", nullable=false, length=50) public String value;
    @Column(name="sort", nullable=false) public Integer sort = 0;
    public CategoryAttributeOption() {}
}
