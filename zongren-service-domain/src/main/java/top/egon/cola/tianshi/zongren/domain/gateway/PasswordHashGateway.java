package top.egon.cola.tianshi.zongren.domain.gateway;

public interface PasswordHashGateway {
    String hash(String rawPassword);

    boolean matches(String rawPassword, String encodedPassword);
}
