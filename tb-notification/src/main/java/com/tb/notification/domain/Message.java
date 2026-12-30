package com.tb.notification.domain;

import jakarta.persistence.*;
import java.time.Instant;

@Entity @Table(name = "message")
public class Message {
    @Id public Long id;
    @Column(name="user_id", nullable=false) public Long userId;
    @Column(name="role", nullable=false, length=16) public String role;
    @Column(name="type", nullable=false, length=48) public String type;
    @Column(name="title", nullable=false, length=120) public String title;
    @Column(name="content", nullable=false, length=500) public String content;
    @Column(name="biz_type", nullable=false, length=16) public String bizType;
    @Column(name="biz_no", nullable=false, length=64) public String bizNo;
    @Column(name="dedup_key", nullable=false, length=64) public String dedupKey;
    @Column(name="read_flag", nullable=false) public Boolean readFlag = false;
    @Column(name="created_at", nullable=false, columnDefinition="DATETIME(3)") public Instant createdAt;
    public Message() {}
}
