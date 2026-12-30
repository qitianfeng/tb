package com.tb.user.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "user")
public class User {
    @Id
    public Long id;

    @Column(name = "phone", nullable = false, length = 20)
    public String phone;

    @Column(name = "password_hash", nullable = false, length = 100)
    public String passwordHash;

    @Column(name = "nickname", nullable = false, length = 20)
    public String nickname;

    @Column(name = "status", nullable = false, length = 16)
    public String status;

    @Column(name = "created_at", nullable = false, columnDefinition = "DATETIME(3)")
    public Instant createdAt;

    @Column(name = "updated_at", nullable = false, columnDefinition = "DATETIME(3)")
    public Instant updatedAt;

    public User() {}
}
