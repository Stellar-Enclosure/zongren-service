package top.egon.cola.tianshi.zongren.facade.dto;

public record InternalCustomerAuthView(
        Long customerId,
        Long tenantId,
        String customerNo,
        String email,
        String phone,
        String nickname,
        String locale,
        boolean eduVerified,
        String eduDomain,
        String appCode,
        int maxOnlineDevices,
        String status,
        boolean newlyRegistered
) {
}
