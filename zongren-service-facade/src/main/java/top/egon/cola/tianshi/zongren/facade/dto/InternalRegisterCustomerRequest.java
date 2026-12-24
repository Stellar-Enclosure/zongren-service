package top.egon.cola.tianshi.zongren.facade.dto;

public record InternalRegisterCustomerRequest(
        Long tenantId,
        String email,
        String phone,
        String password,
        String passwordHash,
        String nickname,
        String locale,
        String appCode
) {
}
