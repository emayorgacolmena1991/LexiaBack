package com.lexia.api.modules.expedientes.coactivas.actuacion;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoactivaMedidaRepository extends JpaRepository<CoactivaMedida, UUID> {

  List<CoactivaMedida> findByTenantIdAndExpedienteIdOrderByCreatedAtDesc(UUID tenantId, UUID expedienteId);

  List<CoactivaMedida> findByTenantIdAndExpedienteIdIn(UUID tenantId, Collection<UUID> expedienteIds);

  /** Medidas con fecha en el conjunto dado: sugerencias de juicios para los oficios SB/SEPS por fecha de providencia. */
  List<CoactivaMedida> findByTenantIdAndFechaIn(UUID tenantId, Collection<java.time.LocalDate> fechas);
}
