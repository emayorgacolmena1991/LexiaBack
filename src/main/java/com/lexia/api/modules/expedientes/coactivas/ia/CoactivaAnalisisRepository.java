package com.lexia.api.modules.expedientes.coactivas.ia;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CoactivaAnalisisRepository extends JpaRepository<CoactivaAnalisis, UUID> {

  Optional<CoactivaAnalisis> findFirstByTenantIdAndExpedienteIdOrderByCreatedAtDesc(
      UUID tenantId, UUID expedienteId);

  Optional<CoactivaAnalisis> findFirstByTenantIdAndExpedienteIdAndEstadoOrderByCreatedAtDesc(
      UUID tenantId, UUID expedienteId, String estado);

  /**
   * Diagnóstico vigente (último {@code ANALIZADO}) de cada expediente, en una sola consulta. Usa
   * {@code ix_coactiva_analisis_expediente (tenant_id, expediente_id, created_at DESC)}.
   */
  @Query(
      value =
          """
          SELECT DISTINCT ON (expediente_id) *
          FROM app.coactiva_analisis
          WHERE tenant_id = :tenantId AND expediente_id IN (:expedienteIds) AND estado = 'ANALIZADO'
          ORDER BY expediente_id, created_at DESC
          """,
      nativeQuery = true)
  List<CoactivaAnalisis> vigentesDe(
      @Param("tenantId") UUID tenantId, @Param("expedienteIds") Collection<UUID> expedienteIds);

  /** {@code app.jobs} no tiene RLS: el filtro por tenant es obligatorio. */
  @Query(
      value =
          """
          SELECT EXISTS (
            SELECT 1 FROM app.jobs
            WHERE tenant_id = :tenantId AND tipo = 'COACTIVA_DIAGNOSTICO'
              AND estado IN ('PENDIENTE', 'EN_PROCESO')
              AND payload->>'expedienteId' = :expedienteId)
          """,
      nativeQuery = true)
  boolean hayDiagnosticoActivo(@Param("tenantId") UUID tenantId, @Param("expedienteId") String expedienteId);
}
