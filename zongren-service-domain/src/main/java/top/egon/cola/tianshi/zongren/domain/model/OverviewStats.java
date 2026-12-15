package top.egon.cola.tianshi.zongren.domain.model;

public record OverviewStats(
        long totalCustomers,
        long activeCustomers,
        long suspendedCustomers,
        long eduVerifiedCustomers,
        long todayNewCustomers,
        long onlineDeviceSessions,
        long activeClientApps
) {
}
