package top.egon.cola.tianshi.zongren.domain.policy;

import org.junit.jupiter.api.Test;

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
    void normalizesPhoneNumbersAndDeviceChannels() {
        assertThat(PhoneNumberPolicy.normalizeE164("13800138000", "CN")).isEqualTo("+8613800138000");
        assertThat(PhoneNumberPolicy.normalizeE164("+8613800138000", "CN")).isEqualTo("+8613800138000");
        assertThat(ChannelAndDevicePolicy.normalizeChannel("Browser")).isEqualTo("web");
        assertThat(ChannelAndDevicePolicy.normalizeChannel("iPad")).isEqualTo("mobile");
        assertThat(ChannelAndDevicePolicy.normalizeChannel(null)).isEqualTo("desktop");
        assertThat(ChannelAndDevicePolicy.buildSlotField("iOS", "iphone:15")).isEqualTo("mobile:iphone_15");
    }
}
