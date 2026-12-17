package top.egon.cola.tianshi.zongren.domain.gateway;

import top.egon.cola.tianshi.zongren.common.ZongrenPageData;
import top.egon.cola.tianshi.zongren.domain.model.Customer;
import top.egon.cola.tianshi.zongren.domain.model.CustomerIdentity;
import top.egon.cola.tianshi.zongren.domain.model.CustomerQueryFilter;
import top.egon.cola.tianshi.zongren.domain.model.OverviewStats;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface CustomerGateway {
    Optional<Customer> findByEmail(long tenantId, String normalizedEmail);

    Optional<Customer> findByPhone(long tenantId, String phoneE164);

    Optional<Customer> findById(long tenantId, long customerId);

    List<Customer> findByIds(long tenantId, Collection<Long> customerIds);

    Customer create(Customer customer);

    Customer updateProfile(long tenantId, long customerId, String nickname, String avatarUrl, String locale, String passwordHash, Instant now);

    void updatePasswordHash(long tenantId, long customerId, String passwordHash, Instant now);

    Customer updatePhone(long tenantId, long customerId, String phoneE164, boolean phoneVerified, Instant now);

    Customer updateEmailAndEdu(long tenantId, long customerId, String email, boolean eduVerified, String eduDomain, Instant now);

    void updateLoginAndEdu(long tenantId, long customerId, boolean eduVerified, String eduDomain, Instant loginAt);

    Customer updateStatus(long tenantId, long customerId, String status, Instant now);

    void upsertIdentity(CustomerIdentity identity);

    List<CustomerIdentity> listIdentities(long tenantId, long customerId);

    ZongrenPageData<Customer> queryPage(CustomerQueryFilter filter);

    OverviewStats queryOverviewStats(long tenantId, Instant todayStartUtc, Instant now, int windowDays);
}
