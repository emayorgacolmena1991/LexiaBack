package com.lexia.api.modules.expedientes.coactivas.expediente;

import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CoactivaExpedienteRepository
    extends JpaRepository<CoactivaExpediente, UUID>, JpaSpecificationExecutor<CoactivaExpediente> {

  Optional<CoactivaExpediente> findByIdAndTenantIdAndDeletedAtIsNull(UUID id, UUID tenantId);

  /** Serializa las fusiones del diagnóstico consolidado por expediente. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query(
      "select e from CoactivaExpediente e "
          + "where e.id = :id and e.tenantId = :tenantId and e.deletedAt is null")
  Optional<CoactivaExpediente> bloquear(@Param("id") UUID id, @Param("tenantId") UUID tenantId);

  Optional<CoactivaExpediente> findByTenantIdAndNroJuicioAndDeletedAtIsNull(UUID tenantId, String nroJuicio);

  Optional<CoactivaExpediente> findByTenantIdAndCaseIdAndDeletedAtIsNull(UUID tenantId, UUID caseId);

  List<CoactivaExpediente> findByTenantIdAndNroJuicioInAndDeletedAtIsNull(
      UUID tenantId, Collection<String> nroJuicios);

  List<CoactivaExpediente> findByTenantIdAndOficinaCodigoInAndDeletedAtIsNull(
      UUID tenantId, Collection<String> oficinaCodigos);

  List<CoactivaExpediente> findByTenantIdAndIdInAndDeletedAtIsNull(UUID tenantId, Collection<UUID> ids);

  @Query(
      "select e.semaforo, count(e) from CoactivaExpediente e "
          + "where e.tenantId = :tenantId and e.deletedAt is null group by e.semaforo")
  List<Object[]> contarPorSemaforo(@Param("tenantId") UUID tenantId);

  @Query(
      "select e.etapaVerificada, count(e) from CoactivaExpediente e "
          + "where e.tenantId = :tenantId and e.deletedAt is null group by e.etapaVerificada")
  List<Object[]> contarPorEtapa(@Param("tenantId") UUID tenantId);

  @Query(
      "select e.estadoOperativo, count(e) from CoactivaExpediente e "
          + "where e.tenantId = :tenantId and e.deletedAt is null group by e.estadoOperativo")
  List<Object[]> contarPorEstado(@Param("tenantId") UUID tenantId);

  @Query(
      "select count(e) from CoactivaExpediente e "
          + "where e.tenantId = :tenantId and e.deletedAt is null and e.etapaSugeridaIa is not null")
  long contarConEtapaSugerida(@Param("tenantId") UUID tenantId);
}
