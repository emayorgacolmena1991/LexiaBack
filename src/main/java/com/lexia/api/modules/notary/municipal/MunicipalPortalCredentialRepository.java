package com.lexia.api.modules.notary.municipal;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MunicipalPortalCredentialRepository
    extends JpaRepository<MunicipalPortalCredential, UUID> {

  Optional<MunicipalPortalCredential> findByNotaryTenantId(UUID notaryTenantId);

  List<MunicipalPortalCredential> findByPortalCode(String portalCode);
}