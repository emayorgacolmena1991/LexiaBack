package com.lexia.api.modules.expedientes.coactivas.reportes;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CoactivaInformeVistaRepository extends JpaRepository<CoactivaInformeVista, UUID> {

  List<CoactivaInformeVista> findByTenantIdAndUserIdOrderByNombreAsc(UUID tenantId, UUID userId);

  Optional<CoactivaInformeVista> findByTenantIdAndUserIdAndNombre(UUID tenantId, UUID userId, String nombre);

  Optional<CoactivaInformeVista> findByIdAndTenantIdAndUserId(UUID id, UUID tenantId, UUID userId);
}
