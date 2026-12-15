package top.egon.cola.tianshi.zongren.domain.model;

public record CustomerQueryFilter(
        long tenantId,
        String keyword,
        String status,
        Boolean eduVerified,
        String appCode,
        int pageNo,
        int pageSize
) {
}
