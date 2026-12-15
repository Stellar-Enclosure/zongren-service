package top.egon.cola.tianshi.zongren.domain.policy;

import top.egon.cola.tianshi.zongren.common.ZongrenBizException;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

public final class AcademicEmailClassifier {

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Za-z0-9._%+\\-]+@([A-Za-z0-9.\\-]+\\.[A-Za-z]{2,})$"
    );

    private static final List<String> EDU_SUFFIXES = List.of(
            ".edu",
            ".edu.cn",
            ".edu.hk",
            ".edu.tw",
            ".edu.sg",
            ".ac.uk",
            ".ac.jp"
    );

    private AcademicEmailClassifier() {
    }

    public record EmailClassification(String normalizedEmail, String domain, boolean academic) {
    }

    public static EmailClassification classify(String rawEmail) {
        if (rawEmail == null || rawEmail.isBlank()) {
            throw new ZongrenBizException(400, "err.invalid_email");
        }
        String normalized = rawEmail.trim().toLowerCase(Locale.ROOT);
        var matcher = EMAIL_PATTERN.matcher(normalized);
        if (!matcher.matches()) {
            throw new ZongrenBizException(400, "err.invalid_email");
        }
        String domain = matcher.group(1);
        boolean academic = isAcademicDomain(domain);
        return new EmailClassification(normalized, domain, academic);
    }

    public static boolean isAcademicDomain(String domain) {
        if (domain == null || domain.isBlank()) {
            return false;
        }
        String lower = domain.trim().toLowerCase(Locale.ROOT);
        for (String suffix : EDU_SUFFIXES) {
            String bareSuffix = suffix.substring(1); // e.g. "edu.cn"
            if (lower.endsWith(suffix) && lower.length() > suffix.length() && !lower.equals(bareSuffix)) {
                return true;
            }
        }
        return false;
    }

    public static String defaultNickname(String normalizedEmail, String explicitNickname) {
        if (explicitNickname != null && !explicitNickname.isBlank()) {
            String trimmed = explicitNickname.trim();
            return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
        }
        int at = normalizedEmail.indexOf('@');
        String local = at > 0 ? normalizedEmail.substring(0, at) : normalizedEmail;
        return local.length() > 64 ? local.substring(0, 64) : local;
    }
}
