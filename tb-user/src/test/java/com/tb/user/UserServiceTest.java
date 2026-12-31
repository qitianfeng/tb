package com.tb.user;

import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.NotFoundException;
import com.tb.user.domain.User;
import com.tb.user.domain.UserRole;
import com.tb.user.repository.UserRepository;
import com.tb.user.repository.UserRoleRepository;
import com.tb.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class UserServiceTest {
    private UserRepository userRepository;
    private UserRoleRepository userRoleRepository;
    private UserService service;

    @BeforeEach
    void setUp() {
        userRepository = mock(UserRepository.class);
        userRoleRepository = mock(UserRoleRepository.class);
        TimeProvider time = () -> Instant.parse("2026-12-27T12:00:00Z");
        service = new UserService(userRepository, userRoleRepository, new SnowflakeIdGenerator(1), time);
    }

    @Test
    void createUserHashesPasswordAndAssignsRoles() {
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRoleRepository.saveAndFlush(any(UserRole.class))).thenAnswer(inv -> inv.getArgument(0));

        User user = service.createUser("13800000001", "abc12345", "淘淘", List.of("BUYER", "MERCHANT"));
        assertTrue(user.id > 0);
        assertEquals("13800000001", user.phone);
        assertEquals("ACTIVE", user.status);
        assertEquals("淘淘", user.nickname);
        assertNotEquals("abc12345", user.passwordHash);
        assertTrue(service.verifyPassword("abc12345", user.passwordHash));
        assertFalse(service.verifyPassword("wrong", user.passwordHash));
        verify(userRoleRepository, times(2)).saveAndFlush(any(UserRole.class));
        verify(userRoleRepository).saveAndFlush(argThatRole("BUYER"));
        verify(userRoleRepository).saveAndFlush(argThatRole("MERCHANT"));
    }

    private static UserRole argThatRole(String role) {
        return org.mockito.ArgumentMatchers.argThat(r -> role.equals(r.role));
    }

    @Test
    void createUserMapsDuplicatePhoneToBadRequest() {
        when(userRepository.saveAndFlush(any(User.class))).thenThrow(new DataIntegrityViolationException("dup"));
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> service.createUser("13800000001", "abc12345", "淘淘", List.of("BUYER")));
        assertTrue(ex.getMessage().contains("已注册"));
    }

    @Test
    void createUserIgnoresDuplicateRoleConstraint() {
        when(userRepository.saveAndFlush(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(userRoleRepository.saveAndFlush(any(UserRole.class))).thenThrow(new DataIntegrityViolationException("dup"));
        User user = service.createUser("13800000001", "abc12345", "淘淘", List.of("BUYER"));
        assertEquals("13800000001", user.phone);
    }

    @Test
    void requireUserAndRoles() {
        User user = new User();
        user.id = 5L;
        user.phone = "13800000001";
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));
        assertEquals(user, service.requireUser(5L));
        assertThrows(NotFoundException.class, () -> service.requireUser(6L));

        UserRole r = new UserRole();
        r.role = "BUYER";
        when(userRoleRepository.findByUserId(5L)).thenReturn(List.of(r));
        assertEquals(List.of("BUYER"), service.roles(5L));
    }

    @Test
    void grantRoleIsIdempotentAndRevokeDelegates() {
        when(userRoleRepository.existsByUserIdAndRole(5L, "MERCHANT")).thenReturn(true);
        service.grantRole(5L, "MERCHANT");
        verify(userRoleRepository, never()).insertIgnore(anyLong(), anyLong(), anyString());

        when(userRoleRepository.existsByUserIdAndRole(5L, "MERCHANT")).thenReturn(false);
        service.grantRole(5L, "MERCHANT");
        verify(userRoleRepository).insertIgnore(anyLong(), eq(5L), eq("MERCHANT"));

        service.revokeRole(5L, "MERCHANT");
        verify(userRoleRepository).deleteRole(5L, "MERCHANT");
    }

    @Test
    void maskedPhoneAndAdminLookup() {
        User user = new User();
        user.id = 5L;
        user.phone = "13800000001";
        when(userRepository.findById(5L)).thenReturn(Optional.of(user));
        when(userRepository.findByPhone("13800000001")).thenReturn(Optional.of(user));

        assertEquals("138****0001", service.maskedPhone(5L));
        assertEquals("****", service.maskedPhone(6L));
        assertEquals("13800000001", service.rawPhone(5L));
        assertEquals(null, service.rawPhone(6L));
        assertEquals(5L, service.adminUserId("13800000001"));
        assertEquals(0L, service.adminUserId("13900000000"));
        assertEquals(0L, service.adminUserId(" "));
        assertEquals(0L, service.adminUserId(null));
    }
}
