package com.logistics.platform.security;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;

/**
 * Stores revoked JWT tokens in Redis until their natural expiration.
 * Fails open gracefully if Redis is unavailable during local non-Docker development.
 */
@Slf4j
@Service
public class TokenBlacklistService {

    private static final String PREFIX = "jwt:blacklist:";

    @Autowired(required = false)
    private StringRedisTemplate redisTemplate;

    public void revokeToken(String token, long remainingTtlMs) {
        if (redisTemplate == null || token == null || token.isBlank() || remainingTtlMs <= 0) {
            return;
        }
        try {
            redisTemplate.opsForValue().set(PREFIX + sha256(token), "revoked", Duration.ofMillis(remainingTtlMs));
        } catch (Exception e) {
            log.warn("[REDIS] Could not store revoked JWT in Redis: {}", e.getMessage());
        }
    }

    public boolean isTokenRevoked(String token) {
        if (redisTemplate == null || token == null || token.isBlank()) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(redisTemplate.hasKey(PREFIX + sha256(token)));
        } catch (Exception e) {
            log.warn("[REDIS] Could not query JWT blacklist in Redis: {}", e.getMessage());
            return false;
        }
    }

    private String sha256(String input) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
        return HexFormat.of().formatHex(hash);
    }
}
