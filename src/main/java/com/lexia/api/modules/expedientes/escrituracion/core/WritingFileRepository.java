package com.lexia.api.modules.expedientes.escrituracion.core;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface WritingFileRepository extends JpaRepository<WritingFile, UUID> {

  Optional<WritingFile> findByCaseIdAndTenantIdAndDeletedAtIsNull(UUID caseId, UUID tenantId);

  List<WritingFile> findByCaseIdInAndTenantIdAndDeletedAtIsNull(
      Collection<UUID> caseIds, UUID tenantId);
}
