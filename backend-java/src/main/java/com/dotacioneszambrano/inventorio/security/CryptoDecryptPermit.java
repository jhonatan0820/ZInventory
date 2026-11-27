package com.dotacioneszambrano.inventorio.security;

import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** One-time permission to decrypt a response issued to this browser session. */
@Component
public class CryptoDecryptPermit {
    private static final String SESSION_ATTRIBUTE = CryptoDecryptPermit.class.getName() + ".issued";
    private static final int MAX_PERMITS = 32;
    private static final long TTL_SECONDS = 120;

    public void register(HttpSession session, String ciphertext) {
        synchronized (session) {
            Map<String, Long> permits = permits(session);
            clean(permits);
            while (permits.size() >= MAX_PERMITS) permits.remove(permits.keySet().iterator().next());
            permits.put(fingerprint(ciphertext), Instant.now().plusSeconds(TTL_SECONDS).getEpochSecond());
        }
    }

    public boolean consume(HttpSession session, String ciphertext) {
        if (session == null || ciphertext == null || ciphertext.isBlank()) return false;
        synchronized (session) {
            Map<String, Long> permits = permits(session);
            clean(permits);
            Long expiresAt = permits.remove(fingerprint(ciphertext));
            return expiresAt != null && expiresAt >= Instant.now().getEpochSecond();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Long> permits(HttpSession session) {
        Object value = session.getAttribute(SESSION_ATTRIBUTE);
        if (value instanceof Map<?, ?>) return (Map<String, Long>) value;
        Map<String, Long> created = new LinkedHashMap<>();
        session.setAttribute(SESSION_ATTRIBUTE, created);
        return created;
    }

    private void clean(Map<String, Long> permits) {
        long now = Instant.now().getEpochSecond();
        permits.entrySet().removeIf(entry -> entry.getValue() < now);
    }

    private String fingerprint(String ciphertext) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(ciphertext.getBytes(StandardCharsets.US_ASCII));
            return java.util.HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }
}
