package com.lexia.api.modules.expedientes.coactivas.actuacion;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CoactivaDocumentoDraftRepository extends JpaRepository<CoactivaDocumentoDraft, UUID> {

  Optional<CoactivaDocumentoDraft> findByTenantIdAndExpedienteIdAndActuacionTipo(
      UUID tenantId, UUID expedienteId, String actuacionTipo);

  Optional<CoactivaDocumentoDraft> findByTenantIdAndExpedienteIdAndActuacionTipoAndAbonoIdIsNullAndAbonosClaveIsNull(
      UUID tenantId, UUID expedienteId, String actuacionTipo);

  Optional<CoactivaDocumentoDraft> findByTenantIdAndExpedienteIdAndActuacionTipoAndAbonoId(
      UUID tenantId, UUID expedienteId, String actuacionTipo, UUID abonoId);

  Optional<CoactivaDocumentoDraft> findByTenantIdAndExpedienteIdAndActuacionTipoAndAbonosClave(
      UUID tenantId, UUID expedienteId, String actuacionTipo, String abonosClave);

  /** Providencias de honorarios por abono ya emitidas (pasaron a firma), con los abonos que cubren. */
  @Query(
      """
      select distinct d from CoactivaDocumentoDraft d
      left join fetch d.abonosIncluidos
      where d.tenantId = :tenantId
        and d.expedienteId = :expedienteId
        and d.actuacionTipo = 'honorarios-abono-providencia'
        and d.actuacionId is not null
      """)
  List<CoactivaDocumentoDraft> providenciasEmitidas(
      @Param("tenantId") UUID tenantId, @Param("expedienteId") UUID expedienteId);

  /** Por cada abono emitido, todos los abonos de su misma providencia (incluido él). */
  default Map<UUID, Set<UUID>> abonosEmitidos(UUID tenantId, UUID expedienteId) {
    Map<UUID, Set<UUID>> emitidos = new HashMap<>();
    for (CoactivaDocumentoDraft draft : providenciasEmitidas(tenantId, expedienteId)) {
      Set<UUID> grupo = draft.getAbonoIds();
      grupo.forEach(id -> emitidos.put(id, grupo));
    }
    return emitidos;
  }

  Optional<CoactivaDocumentoDraft> findByIdAndTenantId(UUID id, UUID tenantId);
}
