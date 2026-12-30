package com.tb.trade.domain;

import jakarta.persistence.*;

@Entity @Table(name = "address")
public class Address {
    @Id public Long id;
    @Column(name="order_id", nullable=false) public Long orderId;
    @Column(name="order_no", nullable=false, length=32) public String orderNo;
    @Column(name="receiver", nullable=false, length=50) public String receiver;
    @Column(name="phone", nullable=false, length=20) public String phone;
    @Column(name="province", nullable=false, length=50) public String province;
    @Column(name="city", nullable=false, length=50) public String city;
    @Column(name="district", nullable=false, length=50) public String district;
    @Column(name="detail", nullable=false, length=200) public String detail;
    public Address() {}
}
