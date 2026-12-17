package top.egon.cola.tianshi.zongren.domain.policy;

import com.google.i18n.phonenumbers.NumberParseException;
import com.google.i18n.phonenumbers.PhoneNumberUtil;
import com.google.i18n.phonenumbers.Phonenumber;
import top.egon.cola.tianshi.zongren.common.ZongrenBizException;

public final class PhoneNumberPolicy {

    private static final PhoneNumberUtil UTIL = PhoneNumberUtil.getInstance();

    private PhoneNumberPolicy() {
    }

    public static String normalizeE164(String rawPhone, String defaultRegion) {
        if (rawPhone == null || rawPhone.isBlank()) {
            throw new ZongrenBizException(400, "err.invalid_phone");
        }
        String trimmed = rawPhone.trim();
        String region = (defaultRegion == null || defaultRegion.isBlank()) ? "CN" : defaultRegion.trim().toUpperCase();
        try {
            Phonenumber.PhoneNumber parsed = UTIL.parse(trimmed, trimmed.startsWith("+") ? null : region);
            if (!UTIL.isPossibleNumber(parsed) || !UTIL.isValidNumber(parsed)) {
                throw new ZongrenBizException(400, "err.invalid_phone");
            }
            return UTIL.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164);
        } catch (NumberParseException ex) {
            throw new ZongrenBizException(400, "err.invalid_phone");
        }
    }

    public static String defaultNickname(String e164, String requested) {
        if (requested != null && !requested.isBlank()) {
            return requested.trim();
        }
        if (e164 != null && e164.length() >= 4) {
            return "用户" + e164.substring(e164.length() - 4);
        }
        return "星垣用户";
    }
}
