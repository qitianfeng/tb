package com.tb.user.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.tb.common.web.UnauthorizedException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class JwtService {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Base64.Encoder ENCODER = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder DECODER = Base64.getUrlDecoder();

    private final byte[] secret;
    private final long ttlSeconds;

    public JwtService(@Value("${tb.security.jwt-secret:}") String secret,
                      @Value("${tb.security.jwt-ttl-seconds:7200}") long ttlSeconds) {
        if (secret == null || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("TB_JWT_SECRET is missing or shorter than 32 bytes");
        }
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.ttlSeconds = ttlSeconds;
    }

    public record Payload(long userId, List<String> roles, long iat, long exp) {}

    public String issue(long userId, List<String> roles) {
        long now = Instant.now().getEpochSecond();
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("alg", "HS256");
        header.put("typ", "JWT");
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("sub", Long.toString(userId));
        body.put("roles", roles == null ? List.of() : roles);
        body.put("iat", now);
        body.put("exp", now + ttlSeconds);
        try {
            String h = ENCODER.encodeToString(MAPPER.writeValueAsBytes(header));
            String p = ENCODER.encodeToString(MAPPER.writeValueAsBytes(body));
            String sig = sign(h + "." + p);
            return h + "." + p + "." + sig;
        } catch (Exception e) {
            throw new IllegalStateException("failed to issue token", e);
        }
    }

    public Payload parse(String token) {
        if (token == null || token.isBlank()) throw new UnauthorizedException("未登录");
        String[] parts = token.split("\\.");
        if (parts.length != 3) throw new UnauthorizedException("登录凭证无效");
        try {
            String expected = sign(parts[0] + "." + parts[1]);
            if (!MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8), parts[2].getBytes(StandardCharsets.UTF_8))) {
                throw new UnauthorizedException("登录凭证无效");
            }
            JsonNode node = MAPPER.readTree(DECODER.decode(parts[1]));
            long exp = node.path("exp").asLong();
            long iat = node.path("iat").asLong();
            if (exp <= Instant.now().getEpochSecond()) {
                throw new UnauthorizedException("登录已过期");
            }
            long userId;
            try {
                userId = Long.parseLong(node.path("sub").asText());
            } catch (Exception e) {
                throw new UnauthorizedException("登录凭证无效");
            }
            List<String> roles = new ArrayList<>();
            if (node.path("roles").isArray()) {
                node.path("roles").forEach(n -> roles.add(n.asText()));
            }
            return new Payload(userId, roles, iat, exp);
        } catch (UnauthorizedException e) {
            throw e;
        } catch (Exception e) {
            throw new UnauthorizedException("登录凭证无效");
        }
    }

    public long ttlSeconds() { return ttlSeconds; }

    private String sign(String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret, "HmacSHA256"));
        return ENCODER.encodeToString(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
    }
}
