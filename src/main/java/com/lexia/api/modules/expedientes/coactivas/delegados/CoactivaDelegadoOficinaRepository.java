package com.lexia.api.modules.expedientes.coactivas.delegados;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CoactivaDelegadoOficinaRepository extends JpaRepository<CoactivaDelegadoOficina, UUID> {

  /** Asignaciones abiertas (sin fecha de cierre) del tenant: lo que hoy muestra la pantalla de admin. */
  List<CoactivaDelegadoOficina> findByTenantIdAndVigenteHastaIsNull(UUID tenantId);

  List<CoactivaDelegadoOficina> findByTenantIdAndDelegadoIdAndVigenteHastaIsNull(UUID tenantId, UUID delegadoId);

  /** Delegados que atendían la agencia el día {@code fecha}. */
  @Query(
      """
      select r from CoactivaDelegadoOficina r
      where r.tenantId = :tenantId and r.oficinaCodigo = :oficina
        and r.vigenteDesde <= :fecha and (r.vigenteHasta is null or r.vigenteHasta >= :fecha)
      """)
  List<CoactivaDelegadoOficina> findVigentes(
      @Param("tenantId") UUID tenantId, @Param("oficina") String oficinaCodigo, @Param("fecha") LocalDate fecha);
}
