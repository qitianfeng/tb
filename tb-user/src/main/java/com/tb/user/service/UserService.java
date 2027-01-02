package com.tb.user.service;

import com.tb.common.id.SnowflakeIdGenerator;
import com.tb.common.spi.TimeProvider;
import com.tb.common.util.MaskUtil;
import com.tb.common.web.BadRequestException;
import com.tb.common.web.NotFoundException;
import com.tb.user.domain.User;
import com.tb.user.domain.UserRole;
import com.tb.user.repository.UserRepository;
import com.tb.user.repository.UserRoleRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class UserService {
    private final UserRepository userRepository;
    private final UserRoleRepository userRoleRepository;
    private final SnowflakeIdGenerator idGenerator;
    private final TimeProvider timeProvider;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder(10);
    private final String dummyHash = passwordEncoder.encode("dummy-password-123");

    public UserService(UserRepository userRepository, UserRoleRepository userRoleRepository,
                       SnowflakeIdGenerator idGenerator, TimeProvider timeProvider) {
        this.userRepository = userRepository;
        this.userRoleRepository = userRoleRepository;
        this.idGenerator = idGenerator;
        this.timeProvider = timeProvider;
    }

    public BCryptPasswordEncoder encoder() { return passwordEncoder; }

    @Transactional
    public User createUser(String phone, String rawPassword, String nickname, List<String> roles) {
        Instant now = timeProvider.now();
        User user = new User();
        user.id = idGenerator.nextId();
        user.phone = phone;
        user.passwordHash = passwordEncoder.encode(rawPassword);
        user.nickname = nickname;
        user.status = "ACTIVE";
        user.createdAt = now;
        user.updatedAt = now;
        try {
            userRepository.saveAndFlush(user);
        } catch (DataIntegrityViolationException e) {
            throw new BadRequestException("该手机号已注册");
        }
        for (String role : roles) {
            UserRole ur = new UserRole();
            ur.id = idGenerator.nextId();
            ur.userId = user.id;
            ur.role = role;
            try {
                userRoleRepository.saveAndFlush(ur);
            } catch (DataIntegrityViolationException ignored) {
                // duplicate role ignored
            }
        }
        return user;
    }

    public Optional<User> findByPhone(String phone) {
        return userRepository.findByPhone(phone);
    }

    public User requireUser(long userId) {
        return userRepository.findById(userId).orElseThrow(() -> new NotFoundException("用户不存在"));
    }

    public List<String> roles(long userId) {
        return userRoleRepository.findByUserId(userId).stream().map(r -> r.role).toList();
    }

    @Transactional
    public void grantRole(long userId, String role) {
        if (userRoleRepository.existsByUserIdAndRole(userId, role)) return;
        userRoleRepository.insertIgnore(idGenerator.nextId(), userId, role);
    }

    @Transactional
    public void revokeRole(long userId, String role) {
        userRoleRepository.deleteRole(userId, role);
    }

    public String maskedPhone(long userId) {
        return userRepository.findById(userId).map(u -> MaskUtil.maskPhone(u.phone)).orElse("****");
    }

    public String rawPhone(long userId) {
        return userRepository.findById(userId).map(u -> u.phone).orElse(null);
    }

    public long adminUserId(String adminPhone) {
        if (adminPhone == null || adminPhone.isBlank()) return 0L;
        return userRepository.findByPhone(adminPhone).map(u -> u.id).orElse(0L);
    }

    public boolean verifyPassword(String raw, String hash) {
        return passwordEncoder.matches(raw, hash);
    }
}
