package com.lexia.api.modules.expedientes.coactivas.expediente;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoactivaChecklistValidacionRepository
    extends JpaRepository<CoactivaChecklistValidacion, UUID> {

  List<CoactivaChecklistValidacion> findByTenantIdAndExpedienteId(UUID tenantId, UUID expedienteId);

  Optional<CoactivaChecklistValidacion> findByTenantIdAndExpedienteIdAndItemCodigo(
      UUID tenantId, UUID expedienteId, String itemCodigo);
}
