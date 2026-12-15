package top.egon.cola.tianshi.zongren.domain.policy;

import org.junit.jupiter.api.Test;
import top.egon.cola.tianshi.zongren.domain.model.ActiveDeviceSlot;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ZongrenDomainPoliciesTest {

    @Test
    void detectsAcademicEmailDomainsAccurately() {
        assertThat(AcademicEmailClassifier.classify("Alice@MIT.edu").academic()).isTrue();
        assertThat(AcademicEmailClassifier.classify("zhangsan@mails.tsinghua.edu.cn").academic()).isTrue();
        assertThat(AcademicEmailClassifier.classify("scholar@hku.edu.hk").academic()).isTrue();
        assertThat(AcademicEmailClassifier.classify("scholar@ntu.edu.tw").academic()).isTrue();
        assertThat(AcademicEmailClassifier.classify("scholar@nus.edu.sg").academic()).isTrue();
        assertThat(AcademicEmailClassifier.classify("research@ox.ac.uk").academic()).isTrue();
        assertThat(AcademicEmailClassifier.classify("lab@u-tokyo.ac.jp").academic()).isTrue();
        assertThat(AcademicEmailClassifier.classify("reader@gmail.com").academic()).isFalse();
        assertThat(AcademicEmailClassifier.classify("fake@myedu.com").academic()).isFalse();
    }

    @Test
    void validatesLoopbackAndCustomSchemePkceRedirectsSafely() throws Exception {
        String rules = "http://127.0.0.1,http://localhost,smartreader://auth/callback";
        assertThat(PkcePolicy.isAllowedRedirectUri("http://127.0.0.1:43110/callback", rules)).isTrue();
        assertThat(PkcePolicy.isAllowedRedirectUri("http://localhost:5173/oauth/cb", rules)).isTrue();
        assertThat(PkcePolicy.isAllowedRedirectUri("smartreader://auth/callback", rules)).isTrue();
        assertThat(PkcePolicy.isAllowedRedirectUri("http://localhost.attacker.example/cb", rules)).isFalse();
        assertThat(PkcePolicy.isAllowedRedirectUri("https://evil.example/cb", rules)).isFalse();

        String verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk-smart-reader-pkce-2026";
        String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(StandardCharsets.US_ASCII))
        );
        assertThat(PkcePolicy.verifyS256Challenge(verifier, challenge)).isTrue();
        assertThat(PkcePolicy.verifyS256Challenge(verifier + "x", challenge)).isFalse();
    }

    @Test
    void evictsOldestDeviceSlotWhenCapExceeded() {
        Map<String, ActiveDeviceSlot> existing = new LinkedHashMap<>();
        existing.put("desktop:dev-1", ActiveDeviceSlot.builder()
                .sessionId("s1").channel("desktop").deviceId("dev-1")
                .loginAt("2026-12-15T01:00:00Z").lastActiveAt("2026-12-15T01:05:00Z").build());
        existing.put("desktop:dev-2", ActiveDeviceSlot.builder()
                .sessionId("s2").channel("desktop").deviceId("dev-2")
                .loginAt("2026-12-15T02:00:00Z").lastActiveAt("2026-12-15T02:05:00Z").build());

        var evicted = ChannelAndDevicePolicy.selectSlotsToEvict(existing, "mobile:dev-3", 2);
        assertThat(evicted).hasSize(1);
        assertThat(evicted.get(0).getKey()).isEqualTo("desktop:dev-1");
    }
}
