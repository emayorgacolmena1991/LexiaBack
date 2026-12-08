package com.lexia.api.modules.expedientes.documentos;

import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ExtractedDataRepository extends JpaRepository<ExtractedData, UUID> {

  List<ExtractedData> findByCaseIdAndTenantIdOrderByFieldLabelAsc(UUID caseId, UUID tenantId);

  List<ExtractedData> findByCaseIdAndTenantIdAndFieldGroupOrderByFieldLabelAsc(
      UUID caseId, UUID tenantId, String fieldGroup);

  void deleteByCaseIdAndTenantIdAndFieldGroupIn(
      UUID caseId, UUID tenantId, Collection<String> fieldGroups);

  /** Expedientes con algún dato extraído (mismo criterio que hasDatos del estado). */
  @Query(
      "select distinct e.caseId from ExtractedData e "
          + "where e.tenantId = :tenantId and e.caseId in :caseIds and e.fieldLabel is not null")
  List<UUID> findCaseIdsConDatos(
      @Param("tenantId") UUID tenantId, @Param("caseIds") Collection<UUID> caseIds);
}
