package com.tb.trade.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "cart_item")
public class CartItem {
    @Id public Long id;
    @Column(name="user_id", nullable=false) public Long userId;
    @Column(name="sku_id", nullable=false) public Long skuId;
    @Column(name="quantity", nullable=false) public Integer quantity;
    @Column(name="selected", nullable=false) public Boolean selected = true;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    @Column(name="updated_at", nullable=false, columnDefinition="DATETIME(3)") public Instant updatedAt;
    public CartItem() {}
}
