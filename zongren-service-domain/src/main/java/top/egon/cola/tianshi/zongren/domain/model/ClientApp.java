package top.egon.cola.tianshi.zongren.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ClientApp {
    private Long id;
    private Long tenantId;
    private String appCode;
    private String clientId;
    private String appNameZh;
    private String appNameEn;
    private String clientType;
    private String redirectUris;
    private String allowedChannels;
    private int defaultMaxDevices;
    private int accessTtlSec;
    private int refreshTtlSec;
    private String status;
    private Instant createdAt;
    private Instant updatedAt;
}
