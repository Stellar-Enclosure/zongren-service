package top.egon.cola.tianshi.zongren.facade.dto;

public record AdminOverviewView(
        long totalCustomers,
        long activeCustomers,
        long suspendedCustomers,
        long eduVerifiedCustomers,
        long todayNewCustomers,
        long onlineDeviceSessions,
        long activeClientApps,
        String issuer,
        String jwksUri,
        String defaultClientId
) {
}
