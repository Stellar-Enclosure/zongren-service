package top.egon.cola.tianshi.zongren.domain.policy;

import java.util.Locale;

public final class ChannelAndDevicePolicy {

    private ChannelAndDevicePolicy() {
    }

    public static String normalizeChannel(String rawChannel) {
        if (rawChannel == null || rawChannel.isBlank()) {
            return "desktop";
        }
        String lower = rawChannel.trim().toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "web", "browser", "h5", "spa" -> "web";
            case "mobile", "ios", "iphone", "ipad", "android", "app", "pad", "tablet" -> "mobile";
            default -> "desktop";
        };
    }

    public static String normalizeDeviceId(String rawDeviceId) {
        if (rawDeviceId == null || rawDeviceId.isBlank()) {
            return "default";
        }
        String cleaned = rawDeviceId.trim().replace(':', '_');
        return cleaned.length() > 96 ? cleaned.substring(0, 96) : cleaned;
    }

    public static String normalizeAppCode(String rawAppCode) {
        if (rawAppCode == null || rawAppCode.isBlank()) {
            return "smart-reader";
        }
        return rawAppCode.trim().toLowerCase(Locale.ROOT);
    }

    public static String buildSlotField(String channel, String deviceId) {
        return normalizeChannel(channel) + ":" + normalizeDeviceId(deviceId);
    }
}
