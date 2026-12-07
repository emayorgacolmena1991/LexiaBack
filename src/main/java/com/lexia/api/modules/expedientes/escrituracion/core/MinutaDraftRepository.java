package com.lexia.api.modules.expedientes.escrituracion.core;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MinutaDraftRepository extends JpaRepository<MinutaDraft, UUID> {

  List<MinutaDraft> findByWritingFileIdAndTenantIdOrderByCreatedAtAsc(
      UUID writingFileId, UUID tenantId);

  Optional<MinutaDraft> findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(
      UUID writingFileId, UUID tenantId);

  List<MinutaDraft> findByWritingFileIdInAndTenantIdOrderByCreatedAtAsc(
      Collection<UUID> writingFileIds, UUID tenantId);
}
