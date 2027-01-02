package com.tb.app;

import com.tb.app.config.AdminSeeder;
import com.tb.user.domain.User;
import com.tb.user.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;
import org.springframework.mock.env.MockEnvironment;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

class AdminSeederTest {
    private static final ApplicationArguments ARGS = mock(ApplicationArguments.class);

    private static MockEnvironment env(String... profiles) {
        MockEnvironment env = new MockEnvironment();
        if (profiles.length > 0) env.setActiveProfiles(profiles);
        return env;
    }

    @Test
    void skipsWhenPhoneOrPasswordMissingInTestProfile() {
        UserService userService = mock(UserService.class);
        new AdminSeeder(userService, null, "pw", env("it")).run(ARGS);
        new AdminSeeder(userService, " ", "pw", env("test")).run(ARGS);
        new AdminSeeder(userService, "13900000000", null, env("it", "test")).run(ARGS);
        new AdminSeeder(userService, "13900000000", " ", env("test")).run(ARGS);
        verify(userService, never()).findByPhone(anyString());
        verify(userService, never()).createUser(anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void failsFastWhenPhoneOrPasswordMissingOutsideTestProfile() {
        UserService userService = mock(UserService.class);
        IllegalStateException ex1 = assertThrows(IllegalStateException.class,
                () -> new AdminSeeder(userService, null, "pw", env()).run(ARGS));
        assertTrue(ex1.getMessage().contains("TB_ADMIN_PHONE"));
        IllegalStateException ex2 = assertThrows(IllegalStateException.class,
                () -> new AdminSeeder(userService, "13900000000", " ", env("local")).run(ARGS));
        assertTrue(ex2.getMessage().contains("TB_ADMIN_PASSWORD"));
        verify(userService, never()).findByPhone(anyString());
    }

    @Test
    void skipsWhenAdminAlreadyExists() {
        UserService userService = mock(UserService.class);
        when(userService.findByPhone("13900000000")).thenReturn(Optional.of(new User()));
        new AdminSeeder(userService, "13900000000", "pw", env("it")).run(ARGS);
        verify(userService, never()).createUser(anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void createsPlatformAdminWhenMissing() {
        UserService userService = mock(UserService.class);
        when(userService.findByPhone("13900000000")).thenReturn(Optional.empty());
        new AdminSeeder(userService, "13900000000", "pw", env("it")).run(ARGS);
        verify(userService).createUser("13900000000", "pw", "平台管理员", List.of("PLATFORM_ADMIN"));
    }
}
