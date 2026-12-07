package com.lexia.api.modules.expedientes.escrituracion.core;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TitleStudyRepository extends JpaRepository<TitleStudy, UUID> {

  Optional<TitleStudy> findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(
      UUID writingFileId, UUID tenantId);

  // Proyección: el lote de bandeja no necesita summary ni validaciones.
  List<EstudioResumen> findByWritingFileIdInAndTenantId(Collection<UUID> writingFileIds, UUID tenantId);

  interface EstudioResumen {
    UUID getId();

    UUID getWritingFileId();

    Instant getCreatedAt();
  }
}
