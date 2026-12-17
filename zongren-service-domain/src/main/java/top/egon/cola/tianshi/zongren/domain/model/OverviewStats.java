package top.egon.cola.tianshi.zongren.domain.model;

import java.util.List;

public record OverviewStats(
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
        List<DailyTrendPoint> dailyTrends,
        List<AppMetricPoint> appBreakdown,
        List<NamedMetricCount> channelBreakdown,
        List<NamedMetricCount> platformBreakdown,
        List<NamedMetricCount> registerSourceBreakdown,
        List<NamedMetricCount> topEduDomains
) {
    public record DailyTrendPoint(
            String date,
            long newCustomers,
            long newEduCustomers,
            long activeUsers
    ) {
    }

    public record AppMetricPoint(
            String appCode,
            long totalCustomers,
            long eduCustomers,
            long onlineSessions
    ) {
    }

    public record NamedMetricCount(
            String code,
            long count
    ) {
    }
}
