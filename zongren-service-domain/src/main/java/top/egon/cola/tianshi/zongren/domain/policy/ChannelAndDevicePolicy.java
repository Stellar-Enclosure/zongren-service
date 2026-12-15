package top.egon.cola.tianshi.zongren.domain.policy;

import top.egon.cola.tianshi.zongren.domain.model.ActiveDeviceSlot;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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
            case "mobile", "ios", "android", "app", "pad", "tablet" -> "mobile";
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

    /**
     * Determines which existing device slots (if any) must be evicted before adding {@code incomingSlotField}
     * so that total active slots do not exceed {@code maxOnlineDevices}.
     */
    public static List<Map.Entry<String, ActiveDeviceSlot>> selectSlotsToEvict(
            Map<String, ActiveDeviceSlot> existingSlots,
            String incomingSlotField,
            int maxOnlineDevices
    ) {
        int cap = Math.max(1, maxOnlineDevices);
        if (existingSlots == null || existingSlots.isEmpty()) {
            return List.of();
        }
        List<Map.Entry<String, ActiveDeviceSlot>> others = new ArrayList<>();
        for (Map.Entry<String, ActiveDeviceSlot> entry : existingSlots.entrySet()) {
            if (!entry.getKey().equals(incomingSlotField)) {
                others.add(entry);
            }
        }
        int excess = (others.size() + 1) - cap;
        if (excess <= 0) {
            return List.of();
        }
        others.sort(Comparator
                .comparingLong((Map.Entry<String, ActiveDeviceSlot> e) -> parseEpochMillis(e.getValue().getLastActiveAt()))
                .thenComparingLong(e -> parseEpochMillis(e.getValue().getLoginAt()))
                .thenComparing(Map.Entry::getKey));
        return List.copyOf(others.subList(0, excess));
    }

    private static long parseEpochMillis(String isoTimestamp) {
        if (isoTimestamp == null || isoTimestamp.isBlank()) {
            return 0L;
        }
        try {
            return Instant.parse(isoTimestamp).toEpochMilli();
        } catch (Exception ignored) {
            return 0L;
        }
    }
}
