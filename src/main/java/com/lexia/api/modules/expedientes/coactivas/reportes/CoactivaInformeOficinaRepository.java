package com.lexia.api.modules.expedientes.coactivas.reportes;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoactivaInformeOficinaRepository extends JpaRepository<CoactivaInformeOficina, UUID> {

  List<CoactivaInformeOficina> findByTenantIdAndInformeId(UUID tenantId, UUID informeId);

  Optional<CoactivaInformeOficina> findByTenantIdAndInformeIdAndOficinaCodigo(
      UUID tenantId, UUID informeId, String oficinaCodigo);
}
