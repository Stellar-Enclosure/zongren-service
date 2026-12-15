package top.egon.cola.tianshi.zongren.domain.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ActiveDeviceSlot {
    private String sessionId;
    private String accessJti;
    private String accessJtiPrev;
    private long accessPrevExpEpochSec;
    private String refreshJti;
    private String refreshJtiPrev;
    private long refreshGraceUntilEpochSec;
    private String appCode;
    private String channel;
    private String deviceId;
    private String deviceName;
    private String platform;
    private String ip;
    private String loginAt;
    private String lastActiveAt;
    private String refreshExpiresAt;
}
