package top.egon.cola.tianshi.zongren.infrastructure.security;

import org.springframework.security.crypto.argon2.Argon2PasswordEncoder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Component;
import top.egon.cola.tianshi.zongren.domain.gateway.PasswordHashGateway;

@Component
public class BCryptPasswordHashGateway implements PasswordHashGateway {

    private static final String BCRYPT_PREFIX = "{bcrypt}";
    private static final String ARGON2_PREFIX = "{argon2}";
    private static final String ARGON2_V58_PREFIX = "{argon2@SpringSecurity_v5_8}";
    private static final String PBKDF2_PREFIX = "{pbkdf2}";
    private static final String PBKDF2_V58_PREFIX = "{pbkdf2@SpringSecurity_v5_8}";

    private final BCryptPasswordEncoder bcryptEncoder = new BCryptPasswordEncoder();
    private final Argon2PasswordEncoder argon2Encoder = Argon2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    private final Pbkdf2PasswordEncoder pbkdf2Encoder = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_8();
    @SuppressWarnings("deprecation")
    private final Pbkdf2PasswordEncoder legacyPbkdf2Encoder = Pbkdf2PasswordEncoder.defaultsForSpringSecurity_v5_5();
    private final PasswordEncoder delegatingEncoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();

    @Override
    public String hash(String rawPassword) {
        return bcryptEncoder.encode(rawPassword);
    }

    @Override
    public boolean matches(String rawPassword, String encodedPassword) {
        if (rawPassword == null || rawPassword.isBlank() || encodedPassword == null || encodedPassword.isBlank()) {
            return false;
        }
        String stored = encodedPassword.trim();
        try {
            if (stored.startsWith(BCRYPT_PREFIX)) {
                return bcryptEncoder.matches(rawPassword, stored.substring(BCRYPT_PREFIX.length()));
            }
            if (stored.startsWith("$2a$") || stored.startsWith("$2b$") || stored.startsWith("$2y$")) {
                return bcryptEncoder.matches(rawPassword, stored);
            }
            if (stored.startsWith(ARGON2_PREFIX)) {
                return argon2Encoder.matches(rawPassword, stored.substring(ARGON2_PREFIX.length()));
            }
            if (stored.startsWith(ARGON2_V58_PREFIX)) {
                return argon2Encoder.matches(rawPassword, stored.substring(ARGON2_V58_PREFIX.length()));
            }
            if (stored.startsWith("$argon2")) {
                return argon2Encoder.matches(rawPassword, stored);
            }
            if (stored.startsWith(PBKDF2_V58_PREFIX)) {
                return pbkdf2Encoder.matches(rawPassword, stored.substring(PBKDF2_V58_PREFIX.length()));
            }
            if (stored.startsWith(PBKDF2_PREFIX)) {
                String rawHash = stored.substring(PBKDF2_PREFIX.length());
                return pbkdf2Encoder.matches(rawPassword, rawHash) || legacyPbkdf2Encoder.matches(rawPassword, rawHash);
            }
            if (stored.startsWith("{")) {
                return delegatingEncoder.matches(rawPassword, stored);
            }
            return pbkdf2Encoder.matches(rawPassword, stored) || legacyPbkdf2Encoder.matches(rawPassword, stored);
        } catch (RuntimeException ignored) {
            return false;
        }
    }
}
