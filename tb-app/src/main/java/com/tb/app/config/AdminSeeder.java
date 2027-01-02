package com.tb.app.config;

import com.tb.common.util.MaskUtil;
import com.tb.user.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class AdminSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);
    private final UserService userService;
    private final String adminPhone;
    private final String adminPassword;
    private final Environment environment;

    public AdminSeeder(UserService userService,
                       @Value("${tb.admin.phone:}") String adminPhone,
                       @Value("${tb.admin.password:}") String adminPassword,
                       Environment environment) {
        this.userService = userService;
        this.adminPhone = adminPhone;
        this.adminPassword = adminPassword;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (adminPhone == null || adminPhone.isBlank() || adminPassword == null || adminPassword.isBlank()) {
            if (isTestProfile()) {
                log.warn("admin seeder skipped in test profile: TB_ADMIN_PHONE or TB_ADMIN_PASSWORD not configured");
                return;
            }
            List<String> missing = new java.util.ArrayList<>();
            if (adminPhone == null || adminPhone.isBlank()) missing.add("TB_ADMIN_PHONE");
            if (adminPassword == null || adminPassword.isBlank()) missing.add("TB_ADMIN_PASSWORD");
            throw new IllegalStateException("缺少必填环境变量: " + String.join(", ", missing));
        }
        if (userService.findByPhone(adminPhone).isPresent()) {
            log.info("admin user already exists phone={}", MaskUtil.maskPhone(adminPhone));
            return;
        }
        userService.createUser(adminPhone, adminPassword, "平台管理员", List.of("PLATFORM_ADMIN"));
        log.info("admin user created phone={}", MaskUtil.maskPhone(adminPhone));
    }

    private boolean isTestProfile() {
        return environment.acceptsProfiles(Profiles.of("test", "it"));
    }
}
