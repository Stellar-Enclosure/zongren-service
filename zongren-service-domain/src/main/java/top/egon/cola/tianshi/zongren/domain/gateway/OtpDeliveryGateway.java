package top.egon.cola.tianshi.zongren.domain.gateway;

public interface OtpDeliveryGateway {

    record OtpDeliveryReceipt(
            String deliveryStatus,
            String providerCode,
            boolean sandboxed
    ) {
    }

    OtpDeliveryReceipt deliverOtp(
            long tenantId,
            String channel,
            String destination,
            String code,
            String purpose,
            String locale,
            String appCode,
            int ttlSeconds
    );
}
