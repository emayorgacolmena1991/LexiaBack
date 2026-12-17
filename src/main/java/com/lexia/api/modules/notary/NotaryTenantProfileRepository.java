package com.lexia.api.modules.notary;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotaryTenantProfileRepository extends JpaRepository<NotaryTenantProfile, UUID> {

  Optional<NotaryTenantProfile> findByRuc(String ruc);

  /**
   * Notarías publicadas (listed) para el catálogo del bufete: incluye las sin vínculo para que pueda
   * solicitarlo; el estado del vínculo se resuelve en NotaryCrossTenantService.
   */
  List<NotaryTenantProfile> findByListedTrueOrderByCantonAscOfficialNameAsc();
}
