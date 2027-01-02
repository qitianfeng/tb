package com.tb.user;

import com.tb.common.web.BadRequestException;
import com.tb.common.web.UnauthorizedException;
import com.tb.user.domain.User;
import com.tb.user.repository.UserRepository;
import com.tb.user.service.AuthService;
import com.tb.user.service.JwtService;
import com.tb.user.service.UserService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AuthServiceTest {
    private static final String SECRET = "0123456789abcdef0123456789abcdef";
    private UserService userService;
    private UserRepository userRepository;
    private JwtService jwtService;
    private BCryptPasswordEncoder encoder;
    private AuthService authService;

    @BeforeEach
    void setUp() {
        userService = mock(UserService.class);
        userRepository = mock(UserRepository.class);
        jwtService = new JwtService(SECRET, 7200);
        encoder = new BCryptPasswordEncoder(4);
        when(userService.encoder()).thenReturn(encoder);
        authService = new AuthService(userService, userRepository, jwtService);
    }

    @Test
    void registerValidatesInputAndCreatesBuyer() {
        when(userRepository.existsByPhone("13800000001")).thenReturn(false);
        User created = new User();
        created.id = 99L;
        when(userService.createUser("13800000001", "abc12345", "小淘", List.of("BUYER"))).thenReturn(created);

        String id = authService.register("13800000001", "abc12345", "  小淘  ");
        assertEquals("99", id);
        verify(userService).createUser("13800000001", "abc12345", "小淘", List.of("BUYER"));
    }

    @Test
    void registerRejectsInvalidFields() {
        assertThrows(BadRequestException.class, () -> authService.register(null, "abc12345", "n"));
        assertThrows(BadRequestException.class, () -> authService.register("12800000001", "abc12345", "n"));
        assertThrows(BadRequestException.class, () -> authService.register("13800000001", "abcdefgh", "n"));
        assertThrows(BadRequestException.class, () -> authService.register("13800000001", "12345678", "n"));
        assertThrows(BadRequestException.class, () -> authService.register("13800000001", "abc1234", "n"));
        assertThrows(BadRequestException.class, () -> authService.register("13800000001", "abc12345", " "));
        assertThrows(BadRequestException.class, () -> authService.register("13800000001", "abc12345", "x".repeat(21)));
        verify(userService, never()).createUser(anyString(), anyString(), anyString(), anyList());
    }

    @Test
    void registerRejectsDuplicatePhone() {
        when(userRepository.existsByPhone("13800000001")).thenReturn(true);
        BadRequestException ex = assertThrows(BadRequestException.class,
                () -> authService.register("13800000001", "abc12345", "n"));
        assertTrue(ex.getMessage().contains("已注册"));
        verify(userService, never()).createUser(anyString(), anyString(), anyString(), anyList());
    }

    @Test
    void loginReturnsTokenAndUser() {
        User user = new User();
        user.id = 7L;
        user.phone = "13800000001";
        user.passwordHash = encoder.encode("abc12345");
        user.nickname = "淘淘";
        user.status = "ACTIVE";
        when(userRepository.findByPhone("13800000001")).thenReturn(Optional.of(user));
        when(userService.roles(7L)).thenReturn(List.of("BUYER"));

        Map<String, Object> resp = authService.login("13800000001", "abc12345");
        assertNotNull(resp.get("token"));
        assertEquals(7200L, resp.get("expiresIn"));
        @SuppressWarnings("unchecked")
        Map<String, Object> u = (Map<String, Object>) resp.get("user");
        assertEquals("7", u.get("id"));
        assertEquals("淘淘", u.get("nickname"));
        assertEquals(List.of("BUYER"), u.get("roles"));
    }

    @Test
    void loginRejectsBadCredentialsAndInactiveUser() {
        assertThrows(BadRequestException.class, () -> authService.login("bad", "abc12345"));
        assertThrows(BadRequestException.class, () -> authService.login("13800000001", ""));
        when(userRepository.findByPhone("13800000001")).thenReturn(Optional.empty());
        assertThrows(UnauthorizedException.class, () -> authService.login("13800000001", "abc12345"));

        User inactive = new User();
        inactive.id = 8L;
        inactive.phone = "13800000002";
        inactive.passwordHash = encoder.encode("abc12345");
        inactive.nickname = "停用";
        inactive.status = "DISABLED";
        when(userRepository.findByPhone("13800000002")).thenReturn(Optional.of(inactive));
        assertThrows(UnauthorizedException.class, () -> authService.login("13800000002", "abc12345"));
    }

    @Test
    void meReturnsCurrentUserAndRejectsInactive() {
        User user = new User();
        user.id = 7L;
        user.nickname = "淘淘";
        user.status = "ACTIVE";
        when(userService.requireUser(7L)).thenReturn(user);
        when(userService.roles(7L)).thenReturn(List.of("BUYER", "MERCHANT"));
        Map<String, Object> me = authService.me(7L);
        assertEquals("7", me.get("id"));
        assertEquals(List.of("BUYER", "MERCHANT"), me.get("roles"));

        user.status = "DISABLED";
        assertThrows(UnauthorizedException.class, () -> authService.me(7L));
    }
}
