package com.lexia.api.modules.expedientes.coactivas.oficios;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CoactivaOficioRepository extends JpaRepository<CoactivaOficio, UUID> {

  Optional<CoactivaOficio> findByIdAndTenantIdAndDeletedAtIsNull(UUID id, UUID tenantId);

  List<CoactivaOficio> findByTenantIdAndIdInAndDeletedAtIsNull(UUID tenantId, Collection<UUID> ids);

  List<CoactivaOficio> findByTenantIdAndOrigenAndClaveImportacionIn(
      UUID tenantId, String origen, Collection<String> claves);

  @Query(
      """
      SELECT o FROM CoactivaOficio o
      WHERE o.tenantId = :tenantId AND o.deletedAt IS NULL
        AND (:anio IS NULL OR o.anio = :anio)
        AND o.tipo IN :tipos
        AND (:oficina IS NULL OR o.oficinaCodigo = :oficina)
        AND (:revision = FALSE OR o.revision = TRUE)
      ORDER BY o.anio DESC, o.tipo, o.secuencial DESC, o.creadoAt
      """)
  List<CoactivaOficio> buscar(
      @Param("tenantId") UUID tenantId,
      @Param("anio") Integer anio,
      @Param("tipos") Collection<String> tipos,
      @Param("oficina") String oficina,
      @Param("revision") boolean revision);

  /** Mayor secuencial vigente de un tipo y año. Null si no queda ninguno. */
  @Query(
      """
      SELECT MAX(o.secuencial) FROM CoactivaOficio o
      WHERE o.tenantId = :tenantId AND o.tipo = :tipo AND o.anio = :anio AND o.deletedAt IS NULL
      """)
  Integer maximoSecuencial(@Param("tenantId") UUID tenantId, @Param("tipo") String tipo, @Param("anio") int anio);

  /**
   * Reserva el siguiente número de un tipo y año. El contador no se conserva: es el máximo de los
   * oficios que siguen vigentes, o cero si no queda ninguno (esta reserva sale 1).
   */
  @Query(
      value =
          """
          INSERT INTO app.coactiva_oficio_secuencia AS s (tenant_id, tipo, anio, ultimo)
          SELECT :tenantId, :tipo, :anio,
                 CASE WHEN COUNT(o.id) = 0 THEN 0 ELSE GREATEST(MAX(o.secuencial), :minimo) END + 1
          FROM app.coactiva_oficio o
          WHERE o.tenant_id = :tenantId AND o.tipo = :tipo AND o.anio = :anio
            AND o.deleted_at IS NULL
          ON CONFLICT (tenant_id, tipo, anio)
          DO UPDATE SET ultimo = (
                  SELECT CASE WHEN COUNT(o.id) = 0 THEN 0 ELSE GREATEST(MAX(o.secuencial), :minimo) END + 1
                  FROM app.coactiva_oficio o
                  WHERE o.tenant_id = s.tenant_id AND o.tipo = s.tipo AND o.anio = s.anio
                    AND o.deleted_at IS NULL
              ),
              actualizado_at = now()
          RETURNING ultimo
          """,
      nativeQuery = true)
  int reservar(@Param("tenantId") UUID tenantId, @Param("tipo") String tipo, @Param("anio") int anio, @Param("minimo") int minimo);

  @Query(
      value =
          "SELECT ultimo FROM app.coactiva_oficio_secuencia WHERE tenant_id = :tenantId AND tipo = :tipo AND anio = :anio",
      nativeQuery = true)
  Integer ultimoReservado(@Param("tenantId") UUID tenantId, @Param("tipo") String tipo, @Param("anio") int anio);

  /** Agencias de la misma unidad (vigentes) que la agencia dada, ella incluida, y el código de la unidad. */
  @Query(
      value =
          """
          SELECT DISTINCT x.codigo FROM (
            SELECT uo2.oficina_codigo AS codigo
            FROM app.coactiva_unidad_oficina uo1
            JOIN app.coactiva_unidad_oficina uo2
              ON uo2.tenant_id = uo1.tenant_id AND uo2.unidad_id = uo1.unidad_id AND uo2.vigente_hasta IS NULL
            WHERE uo1.tenant_id = :tenantId AND uo1.oficina_codigo = :oficina AND uo1.vigente_hasta IS NULL
            UNION
            SELECT u.codigo FROM app.coactiva_unidad_oficina uo
            JOIN app.coactiva_unidad u ON u.id = uo.unidad_id AND u.tenant_id = uo.tenant_id
            WHERE uo.tenant_id = :tenantId AND uo.oficina_codigo = :oficina AND uo.vigente_hasta IS NULL
            UNION
            SELECT CAST(:oficina AS VARCHAR)
          ) x
          """,
      nativeQuery = true)
  List<String> oficinasDeLaUnidad(@Param("tenantId") UUID tenantId, @Param("oficina") String oficina);

  boolean existsByTenantIdAndNumeroNormalizadoAndDeletedAtIsNull(UUID tenantId, String numeroNormalizado);

  /** Oficios del mismo tipo, fecha de providencia y oficina que aún no se han enviado (candidatos a agrupar). */
  List<CoactivaOficio> findByTenantIdAndTipoAndFechaProvidenciaAndOficinaCodigoAndFechaEnvioIsNullAndOrigenNotAndDeletedAtIsNull(
      UUID tenantId, String tipo, java.time.LocalDate fechaProvidencia, String oficinaCodigo, String origen);

  boolean existsByTenantIdAndTipoAndAnioAndSecuencialAndOrigenNotAndDeletedAtIsNull(
      UUID tenantId, String tipo, Integer anio, Integer secuencial, String origen);
}
