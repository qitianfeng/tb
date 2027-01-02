package com.tb.catalog.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "stock_flow")
public class StockFlow {
    @Id public Long id;
    @Column(name="sku_id", nullable=false) public Long skuId;
    @Column(name="change_type", nullable=false, length=16) public String changeType;
    @Column(name="change_qty", nullable=false) public Integer changeQty;
    @Column(name="before_stock", nullable=false) public Integer beforeStock;
    @Column(name="after_stock", nullable=false) public Integer afterStock;
    @Column(name="before_locked", nullable=false) public Integer beforeLocked;
    @Column(name="after_locked", nullable=false) public Integer afterLocked;
    @Column(name="before_sold", nullable=false) public Integer beforeSold;
    @Column(name="after_sold", nullable=false) public Integer afterSold;
    @Column(name="source_type", nullable=false, length=16) public String sourceType;
    @Column(name="source_no", nullable=false, length=32) public String sourceNo;
    @Column(name="reason", nullable=false, length=64) public String reason;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    public StockFlow() {}
}
