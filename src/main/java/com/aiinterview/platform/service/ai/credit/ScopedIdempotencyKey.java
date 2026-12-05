package com.aiinterview.platform.service.ai.credit;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

/** Creates a short, user-scoped key so unrelated flows cannot share idempotency state. */
public final class ScopedIdempotencyKey {
    private ScopedIdempotencyKey() {}

    public static String forUser(String scope, Long userId, String clientKey) {
        if (scope == null || userId == null || clientKey == null) {
            throw new IllegalArgumentException("Idempotency scope, user and key are required");
        }
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((scope + "|" + userId + "|" + clientKey).getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder(digest.length * 2);
            for (byte b : digest) result.append(String.format("%02x", b));
            return result.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
    }
}
