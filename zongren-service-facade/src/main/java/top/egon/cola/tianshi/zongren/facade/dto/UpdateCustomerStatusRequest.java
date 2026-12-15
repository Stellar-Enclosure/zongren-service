package top.egon.cola.tianshi.zongren.facade.dto;

public record UpdateCustomerStatusRequest(
        String status,
        String reason
) {
}
