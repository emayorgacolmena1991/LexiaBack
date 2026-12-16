package com.lexia.api.modules.expedientes.escrituracion.core;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.Collection;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface TitleObservationRepository extends JpaRepository<TitleObservation, UUID> {

  Optional<TitleObservation> findByIdAndTenantId(UUID id, UUID tenantId);

  List<TitleObservation> findByTitleStudyIdAndTenantIdOrderByCreatedAtAsc(
      UUID titleStudyId, UUID tenantId);

  List<TitleObservation> findByTenantIdAndStatusOrderByCreatedAtAsc(UUID tenantId, String status);

  void deleteByTitleStudyIdAndTenantId(UUID titleStudyId, UUID tenantId);

  /** Estudios con al menos una observación no resuelta (mismo criterio que pendientes()). */
  @Query(
      "select distinct o.titleStudyId from TitleObservation o "
          + "where o.tenantId = :tenantId and o.titleStudyId in :studyIds "
          + "and (o.status is null or o.status <> 'RESOLVED')")
  List<UUID> findTitleStudyIdsConObservacionesAbiertas(
      @Param("tenantId") UUID tenantId, @Param("studyIds") Collection<UUID> studyIds);
}
