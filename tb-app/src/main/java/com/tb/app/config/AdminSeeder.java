package com.tb.app.config;

import com.tb.common.util.MaskUtil;
import com.tb.user.service.UserService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
public class AdminSeeder implements ApplicationRunner {
    private static final Logger log = LoggerFactory.getLogger(AdminSeeder.class);
    private final UserService userService;
    private final String adminPhone;
    private final String adminPassword;

    public AdminSeeder(UserService userService,
                       @Value("${tb.admin.phone:}") String adminPhone,
                       @Value("${tb.admin.password:}") String adminPassword) {
        this.userService = userService;
        this.adminPhone = adminPhone;
        this.adminPassword = adminPassword;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (adminPhone == null || adminPhone.isBlank() || adminPassword == null || adminPassword.isBlank()) {
            log.warn("admin seeder skipped: TB_ADMIN_PHONE or TB_ADMIN_PASSWORD not configured");
            return;
        }
        if (userService.findByPhone(adminPhone).isPresent()) {
            log.info("admin user already exists phone={}", MaskUtil.maskPhone(adminPhone));
            return;
        }
        userService.createUser(adminPhone, adminPassword, "平台管理员", List.of("PLATFORM_ADMIN"));
        log.info("admin user created phone={}", MaskUtil.maskPhone(adminPhone));
    }
}
