package top.egon.cola.tianshi.zongren.facade.dto;

import java.util.List;

public record AdminOverviewView(
        long totalCustomers,
        long activeCustomers,
        long suspendedCustomers,
        long eduVerifiedCustomers,
        long passwordConfiguredCustomers,
        long todayNewCustomers,
        long active7dCustomers,
        long onlineDeviceSessions,
        long activeClientApps,
        int windowDays,
        List<DailyTrendItem> dailyTrends,
        List<AppOverviewItem> appBreakdown,
        List<MetricCountItem> channelBreakdown,
        List<MetricCountItem> platformBreakdown,
        List<MetricCountItem> registerSourceBreakdown,
        List<MetricCountItem> topEduDomains
) {
    public record DailyTrendItem(
            String date,
            long newCustomers,
            long newEduCustomers,
            long activeUsers
    ) {
    }

    public record AppOverviewItem(
            String appCode,
            String appNameZh,
            String appNameEn,
            long totalCustomers,
            long eduCustomers,
            long onlineSessions
    ) {
    }

    public record MetricCountItem(
            String code,
            long count
    ) {
    }
}
