package com.lexia.api.modules.expedientes.coactivas.oficios;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoactivaOficioEmbargoRepository extends JpaRepository<CoactivaOficioEmbargo, UUID> {

  List<CoactivaOficioEmbargo> findByTenantIdAndOficioIdInOrderByOrdenAsc(UUID tenantId, Collection<UUID> oficioIds);

  Optional<CoactivaOficioEmbargo> findByIdAndTenantId(UUID id, UUID tenantId);

  void deleteByTenantIdAndOficioId(UUID tenantId, UUID oficioId);
}
