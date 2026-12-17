package top.egon.cola.tianshi.zongren.facade.dto;

import java.util.List;

public record BatchCustomerQueryRequest(
        Long tenantId,
        List<Long> customerIds
) {
}
