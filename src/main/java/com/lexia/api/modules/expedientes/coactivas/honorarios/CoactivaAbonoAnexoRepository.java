package com.lexia.api.modules.expedientes.coactivas.honorarios;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoactivaAbonoAnexoRepository extends JpaRepository<CoactivaAbonoAnexo, UUID> {

  List<CoactivaAbonoAnexo> findByTenantIdAndAbonoIdAndDeletedAtIsNullOrderByOrdenAsc(
      UUID tenantId, UUID abonoId);

  Optional<CoactivaAbonoAnexo> findByIdAndTenantIdAndAbonoIdAndDeletedAtIsNull(
      UUID id, UUID tenantId, UUID abonoId);

  long countByTenantIdAndAbonoIdAndDeletedAtIsNull(UUID tenantId, UUID abonoId);
}
