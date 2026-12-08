package com.lexia.api.modules.expedientes.coactivas.oficios;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoactivaOficioExpedienteRepository extends JpaRepository<CoactivaOficioExpediente, UUID> {

  List<CoactivaOficioExpediente> findByTenantIdAndOficioIdIn(UUID tenantId, Collection<UUID> oficioIds);

  List<CoactivaOficioExpediente> findByTenantIdAndExpedienteIdIn(UUID tenantId, Collection<UUID> expedienteIds);

  Optional<CoactivaOficioExpediente> findByTenantIdAndOficioIdAndExpedienteId(
      UUID tenantId, UUID oficioId, UUID expedienteId);
}
