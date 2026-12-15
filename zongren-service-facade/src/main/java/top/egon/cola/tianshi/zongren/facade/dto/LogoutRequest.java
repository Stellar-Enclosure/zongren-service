package top.egon.cola.tianshi.zongren.facade.dto;

public record LogoutRequest(
        String refreshToken,
        Boolean allDevices
) {
}
