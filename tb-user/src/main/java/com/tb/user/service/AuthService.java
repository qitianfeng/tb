package com.tb.user.service;

import com.tb.common.web.BadRequestException;
import com.tb.common.web.UnauthorizedException;
import com.tb.user.domain.User;
import com.tb.user.repository.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Service
public class AuthService {
    private static final Pattern PHONE = Pattern.compile("^1[3-9]\\d{9}$");
    private static final Pattern PASSWORD = Pattern.compile("^(?=.*[A-Za-z])(?=.*\\d).{8,32}$");

    private final UserService userService;
    private final UserRepository userRepository;
    private final JwtService jwtService;
    private final org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder encoder;

    public AuthService(UserService userService, UserRepository userRepository, JwtService jwtService) {
        this.userService = userService;
        this.userRepository = userRepository;
        this.jwtService = jwtService;
        this.encoder = userService.encoder();
    }

    @Transactional
    public String register(String phone, String password, String nickname) {
        if (phone == null || !PHONE.matcher(phone).matches()) {
            throw new BadRequestException("手机号格式不正确");
        }
        if (password == null || !PASSWORD.matcher(password).matches()) {
            throw new BadRequestException("密码需为8-32位且同时包含字母和数字");
        }
        String nick = nickname == null ? "" : nickname.trim();
        if (nick.isEmpty() || nick.length() > 20) {
            throw new BadRequestException("昵称长度需为1-20个字符");
        }
        if (userRepository.existsByPhone(phone)) {
            throw new BadRequestException("该手机号已注册");
        }
        User user = userService.createUser(phone, password, nick, List.of("BUYER"));
        return Long.toString(user.id);
    }

    public Map<String, Object> login(String phone, String password) {
        if (phone == null || !PHONE.matcher(phone).matches()) {
            throw new BadRequestException("手机号格式不正确");
        }
        if (password == null || password.isEmpty()) {
            throw new BadRequestException("密码不能为空");
        }
        User user = userRepository.findByPhone(phone).orElse(null);
        boolean ok = false;
        if (user == null) {
            encoder.matches(password, "$2a$10$7EqJtq98hPqEX7fNZaFWoOhi5B0O5w0hZ0J0J0J0J0J0J0J0J0J0O");
        } else {
            ok = "ACTIVE".equals(user.status) && encoder.matches(password, user.passwordHash);
        }
        if (user == null || !ok) {
            throw new UnauthorizedException("手机号或密码错误");
        }
        List<String> roles = userService.roles(user.id);
        String token = jwtService.issue(user.id, roles);
        Map<String, Object> resp = new java.util.LinkedHashMap<>();
        resp.put("token", token);
        resp.put("expiresIn", jwtService.ttlSeconds());
        Map<String, Object> u = new java.util.LinkedHashMap<>();
        u.put("id", Long.toString(user.id));
        u.put("nickname", user.nickname);
        u.put("roles", roles);
        resp.put("user", u);
        return resp;
    }

    public Map<String, Object> me(long userId) {
        User user = userService.requireUser(userId);
        if (!"ACTIVE".equals(user.status)) throw new UnauthorizedException("用户不可用");
        Map<String, Object> u = new java.util.LinkedHashMap<>();
        u.put("id", Long.toString(user.id));
        u.put("nickname", user.nickname);
        u.put("roles", userService.roles(user.id));
        return u;
    }
}
