package com.tb.user.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "user_role")
public class UserRole {
    @Id
    public Long id;

    @Column(name = "user_id", nullable = false)
    public Long userId;

    @Column(name = "role", nullable = false, length = 24)
    public String role;

    public UserRole() {}
}
