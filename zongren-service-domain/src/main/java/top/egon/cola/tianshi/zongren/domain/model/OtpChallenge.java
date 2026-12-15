package top.egon.cola.tianshi.zongren.domain.model;

public record OtpChallenge(
        String code,
        String email,
        String purpose,
        long createdAtEpochSec,
        long expiresAtEpochSec
) {
}
