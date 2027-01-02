package com.tb.user.repository;

import com.tb.user.domain.UserRole;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface UserRoleRepository extends JpaRepository<UserRole, Long> {
    List<UserRole> findByUserId(Long userId);
    boolean existsByUserIdAndRole(Long userId, String role);

    @Modifying
    @Query(value = "INSERT IGNORE INTO user_role (id, user_id, role) VALUES (:id, :userId, :role)", nativeQuery = true)
    int insertIgnore(@Param("id") long id, @Param("userId") long userId, @Param("role") String role);

    @Modifying
    @Query(value = "DELETE FROM user_role WHERE user_id = :userId AND role = :role", nativeQuery = true)
    int deleteRole(@Param("userId") long userId, @Param("role") String role);
}
