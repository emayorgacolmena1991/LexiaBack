package com.lexia.api.modules.notary;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface NotaryRemisionRepository extends JpaRepository<NotaryRemision, UUID> {

  List<NotaryRemision> findByNotaryTenantIdOrderByEmitidoEnDesc(UUID notaryTenantId);

  /** Envíos del bufete: filtro explícito por tenant (1.2); índice ix_notary_remision_firm (V79). */
  Page<NotaryRemision> findByFirmTenantId(UUID firmTenantId, Pageable pageable);

  Page<NotaryRemision> findByFirmTenantIdAndEstado(UUID firmTenantId, String estado, Pageable pageable);

  List<NotaryRemision> findByFirmTenantIdAndFirmLegalCaseId(
      UUID firmTenantId, UUID firmLegalCaseId);

  Optional<NotaryRemision> findFirstByFirmTenantIdAndFirmLegalCaseIdAndEstadoNotInOrderByEmitidoEnDesc(
      UUID firmTenantId, UUID firmLegalCaseId, Collection<String> estados);

  Optional<NotaryRemision> findFirstByFirmTenantIdAndFirmLegalCaseIdOrderByEmitidoEnDesc(
      UUID firmTenantId, UUID firmLegalCaseId);

  /** Tabla de control sin RLS: el tenant va explícito en el filtro. */
  List<NotaryRemision> findByFirmTenantIdAndFirmLegalCaseIdIn(
      UUID firmTenantId, Collection<UUID> firmLegalCaseIds);

  List<NotaryRemision> findByNotaryTenantIdAndEstadoOrderByEmitidoEnDesc(
      UUID notaryTenantId, String estado);

  List<NotaryRemision> findByNotaryTenantIdAndEstadoInOrderByEmitidoEnDesc(
      UUID notaryTenantId, Collection<String> estados);
}
