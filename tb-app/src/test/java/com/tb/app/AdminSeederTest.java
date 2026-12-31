package com.tb.app;

import com.tb.app.config.AdminSeeder;
import com.tb.user.domain.User;
import com.tb.user.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.boot.ApplicationArguments;

import java.util.List;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminSeederTest {
    private static final ApplicationArguments ARGS = mock(ApplicationArguments.class);

    @Test
    void skipsWhenPhoneOrPasswordMissing() {
        UserService userService = mock(UserService.class);
        new AdminSeeder(userService, null, "pw").run(ARGS);
        new AdminSeeder(userService, " ", "pw").run(ARGS);
        new AdminSeeder(userService, "13900000000", null).run(ARGS);
        new AdminSeeder(userService, "13900000000", " ").run(ARGS);
        verify(userService, never()).findByPhone(anyString());
        verify(userService, never()).createUser(anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void skipsWhenAdminAlreadyExists() {
        UserService userService = mock(UserService.class);
        when(userService.findByPhone("13900000000")).thenReturn(Optional.of(new User()));
        new AdminSeeder(userService, "13900000000", "pw").run(ARGS);
        verify(userService, never()).createUser(anyString(), anyString(), anyString(), org.mockito.ArgumentMatchers.anyList());
    }

    @Test
    void createsPlatformAdminWhenMissing() {
        UserService userService = mock(UserService.class);
        when(userService.findByPhone("13900000000")).thenReturn(Optional.empty());
        new AdminSeeder(userService, "13900000000", "pw").run(ARGS);
        verify(userService).createUser("13900000000", "pw", "平台管理员", List.of("PLATFORM_ADMIN"));
    }
}
