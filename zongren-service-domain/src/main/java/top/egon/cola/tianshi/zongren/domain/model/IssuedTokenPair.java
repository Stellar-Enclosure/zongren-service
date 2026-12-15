package top.egon.cola.tianshi.zongren.domain.model;

import java.time.Instant;

public record IssuedTokenPair(
        String accessToken,
        String accessJti,
        Instant accessExpiresAt,
        long expiresIn,
        String refreshToken,
        String refreshJti,
        Instant refreshExpiresAt,
        long refreshExpiresIn
) {
}
