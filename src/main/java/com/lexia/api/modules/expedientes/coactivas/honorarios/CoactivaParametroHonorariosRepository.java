package com.lexia.api.modules.expedientes.coactivas.honorarios;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CoactivaParametroHonorariosRepository
    extends JpaRepository<CoactivaParametroHonorarios, UUID> {

  /** Vigencias que cubren la fecha, la más reciente primero. */
  @Query(
      """
      select p from CoactivaParametroHonorarios p
      where p.tenantId = :tenantId
        and p.vigenteDesde <= :fecha
        and (p.vigenteHasta is null or p.vigenteHasta >= :fecha)
      order by p.vigenteDesde desc
      """)
  List<CoactivaParametroHonorarios> vigentesEn(
      @Param("tenantId") UUID tenantId, @Param("fecha") LocalDate fecha);

  /** Vigencia abierta (sin fecha de cierre), si existe. */
  Optional<CoactivaParametroHonorarios> findFirstByTenantIdAndVigenteHastaIsNullOrderByVigenteDesdeDesc(
      UUID tenantId);
}
