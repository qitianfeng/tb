package com.tb.trade.domain;

import jakarta.persistence.*;

@Entity @Table(name = "order_item")
public class OrderItem {
    @Id public Long id;
    @Column(name="order_id", nullable=false) public Long orderId;
    @Column(name="order_no", nullable=false, length=32) public String orderNo;
    @Column(name="spu_id", nullable=false) public Long spuId;
    @Column(name="sku_id", nullable=false) public Long skuId;
    @Column(name="spu_title", nullable=false, length=120) public String spuTitle;
    @Column(name="spec_text", nullable=false, length=255) public String specText;
    @Column(name="price", nullable=false) public Long price;
    @Column(name="quantity", nullable=false) public Integer quantity;
    @Column(name="item_amount", nullable=false) public Long itemAmount;
    public OrderItem() {}
}
