package com.lexia.api.modules.expedientes.coactivas.expediente;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoactivaNotificacionRepository extends JpaRepository<CoactivaNotificacion, UUID> {

  List<CoactivaNotificacion> findByTenantIdAndExpedienteIdAndDeletedAtIsNullOrderByFechaAscCreatedAtAsc(
      UUID tenantId, UUID expedienteId);

  List<CoactivaNotificacion> findByTenantIdAndExpedienteIdInAndDeletedAtIsNullOrderByFechaAscCreatedAtAsc(
      UUID tenantId, Collection<UUID> expedienteIds);

  Optional<CoactivaNotificacion> findByIdAndTenantIdAndDeletedAtIsNull(UUID id, UUID tenantId);
}
