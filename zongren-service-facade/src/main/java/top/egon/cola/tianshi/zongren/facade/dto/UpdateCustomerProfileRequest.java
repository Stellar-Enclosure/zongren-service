package top.egon.cola.tianshi.zongren.facade.dto;

public record UpdateCustomerProfileRequest(
        String nickname,
        String avatarUrl,
        String locale,
        String password
) {
}
