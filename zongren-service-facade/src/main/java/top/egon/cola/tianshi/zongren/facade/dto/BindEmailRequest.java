package top.egon.cola.tianshi.zongren.facade.dto;

public record BindEmailRequest(
        String email,
        String otpCode
) {
}
