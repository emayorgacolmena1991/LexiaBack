package com.lexia.api.modules.expedientes.coactivas.honorarios;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoactivaAbonoRepository extends JpaRepository<CoactivaAbono, UUID> {

  List<CoactivaAbono> findByTenantIdAndExpedienteIdAndDeletedAtIsNullOrderByFechaAscCreadoAtAsc(
      UUID tenantId, UUID expedienteId);

  /** Último abono vigente del expediente: el que alimenta providencia e informe. */
  Optional<CoactivaAbono> findFirstByTenantIdAndExpedienteIdAndDeletedAtIsNullOrderByFechaDescCreadoAtDesc(
      UUID tenantId, UUID expedienteId);

  Optional<CoactivaAbono> findByIdAndTenantIdAndExpedienteIdAndDeletedAtIsNull(
      UUID id, UUID tenantId, UUID expedienteId);

  boolean existsByTenantIdAndExpedienteIdAndDeletedAtIsNull(UUID tenantId, UUID expedienteId);

  boolean existsByTenantIdAndExpedienteIdAndComprobanteAndDeletedAtIsNull(
      UUID tenantId, UUID expedienteId, String comprobante);
}
