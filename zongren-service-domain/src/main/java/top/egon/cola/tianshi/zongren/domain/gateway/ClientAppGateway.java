package top.egon.cola.tianshi.zongren.domain.gateway;

import top.egon.cola.tianshi.zongren.domain.model.ClientApp;

import java.util.List;
import java.util.Optional;

public interface ClientAppGateway {
    Optional<ClientApp> findByClientId(String clientId);

    Optional<ClientApp> findFirstByAppCode(long tenantId, String appCode);

    Optional<ClientApp> findById(long id);

    List<ClientApp> listByTenant(long tenantId);

    ClientApp create(ClientApp app);

    ClientApp update(ClientApp app);

    long countActiveByTenant(long tenantId);
}
