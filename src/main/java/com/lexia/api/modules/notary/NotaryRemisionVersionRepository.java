package com.lexia.api.modules.notary;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface NotaryRemisionVersionRepository
    extends JpaRepository<NotaryRemisionVersion, UUID> {

  /** Número de la versión vigente por remisión, en una sola consulta para una página. */
  interface VersionVigente {
    UUID getRemisionId();

    int getVersionNo();
  }

  @Query(
      "select v.remisionId as remisionId, max(v.versionNo) as versionNo "
          + "from NotaryRemisionVersion v where v.remisionId in :remisionIds group by v.remisionId")
  List<VersionVigente> versionesVigentes(@Param("remisionIds") Collection<UUID> remisionIds);

  Optional<NotaryRemisionVersion> findFirstByRemisionIdOrderByVersionNoDesc(UUID remisionId);

  Optional<NotaryRemisionVersion> findByRemisionIdAndVersionNo(UUID remisionId, int versionNo);

  List<NotaryRemisionVersion> findByRemisionIdOrderByVersionNoDesc(UUID remisionId);
}
