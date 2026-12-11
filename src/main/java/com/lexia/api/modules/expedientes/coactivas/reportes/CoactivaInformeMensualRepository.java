package com.lexia.api.modules.expedientes.coactivas.reportes;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoactivaInformeMensualRepository extends JpaRepository<CoactivaInformeMensual, UUID> {

  Optional<CoactivaInformeMensual> findByTenantIdAndPeriodo(UUID tenantId, String periodo);

  Optional<CoactivaInformeMensual> findByIdAndTenantId(UUID id, UUID tenantId);
}
