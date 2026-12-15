package top.egon.cola.tianshi.zongren.domain.gateway;

public interface BoduEntitlementGateway {
    int resolveMaxOnlineDevices(long tenantId, long customerId, String appCode, int defaultMaxDevices);

    void bootstrapNewCustomer(long tenantId, long customerId, String appCode, boolean eduVerified);
}
