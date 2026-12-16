package com.lexia.api.modules.ia.llm;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** Reglas de cotejo activas del tenant (app.regla_cotejo, V137) para un producto y cantón. */
@Service
public class ReglasCotejoService {

  public static final String DECIDE_IA = "IA";
  public static final String DECIDE_JAVA = "JAVA";
  public static final String DECIDE_MIXTA = "MIXTA";

  /**
   * Aplica si el producto está en productos, o una condición confirmada está en condiciones, o ambos
   * vacíos (todos los casos). {@code NOT ? OR activa}: con {@code soloActivas=false} lee también las
   * inactivas (solo lo usan los tests de lectura).
   */
  private static final String SQL =
      """
      SELECT codigo, texto, severidad_base FROM app.regla_cotejo
      WHERE tenant_id = ? AND (NOT ? OR activa) AND decide = ?
        AND (canton IS NULL OR UPPER(canton) = ?)
        AND (? = ANY (productos)
             OR (condiciones IS NOT NULL AND condiciones && ?::text[])
             OR (cardinality(productos) = 0 AND COALESCE(cardinality(condiciones), 0) = 0))
      ORDER BY codigo
      """;

  /** Solo condición, sin productos, y la condición no confirmada: {@link #pendientesDeCondicion}. */
  private static final String SQL_PENDIENTES =
      """
      SELECT codigo, texto, severidad_base, condiciones FROM app.regla_cotejo
      WHERE tenant_id = ? AND activa AND decide = ?
        AND (canton IS NULL OR UPPER(canton) = ?)
        AND cardinality(productos) = 0
        AND COALESCE(cardinality(condiciones), 0) > 0
        AND NOT (condiciones && ?::text[])
      ORDER BY codigo
      """;

  public record Regla(String codigo, String texto, String severidadBase) {}

  private final JdbcTemplate jdbc;

  public ReglasCotejoService(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  /**
   * Reglas activas que decide {@code decide}; canton null = regla para todos los cantones.
   * {@code condicionesConfirmadas}: las del caso (RequisitosService.condicionesConfirmadas). La
   * consulta corre en la misma conexión y transacción que fija {@code app.current_tenant_id}, igual
   * que IngestaMasivaEscrituracionService.aplicarTenant.
   */
  @Transactional(readOnly = true)
  public List<Regla> activas(
      UUID tenantId,
      String productCode,
      String canton,
      String decide,
      Collection<String> condicionesConfirmadas) {
    if (tenantId == null) {
      return List.of();
    }
    String cantonNorm = StringUtils.hasText(canton) ? canton.trim().toUpperCase(Locale.ROOT) : null;
    String producto = StringUtils.hasText(productCode) ? productCode.trim() : "";
    List<String> condiciones =
        condicionesConfirmadas == null
            ? List.of()
            : condicionesConfirmadas.stream()
                .filter(StringUtils::hasText)
                .map(c -> c.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
    return reglasAplicables(tenantId, producto, cantonNorm, decide, condiciones, true);
  }

  /**
   * Reglas activas solo por condición (sin productos) que el caso NO tiene confirmada: entran al
   * prompt con el prefijo "Aplica solo si…" para que la IA decida si aplican. Las confirmadas ya
   * vienen en {@link #activas} sin prefijo.
   */
  @Transactional(readOnly = true)
  public List<Regla> pendientesDeCondicion(
      UUID tenantId, String canton, String decide, Collection<String> condicionesConfirmadas) {
    if (tenantId == null) {
      return List.of();
    }
    String cantonNorm = StringUtils.hasText(canton) ? canton.trim().toUpperCase(Locale.ROOT) : null;
    List<String> confirmadas =
        condicionesConfirmadas == null
            ? List.of()
            : condicionesConfirmadas.stream()
                .filter(StringUtils::hasText)
                .map(c -> c.trim().toUpperCase(Locale.ROOT))
                .distinct()
                .toList();
    return jdbc.execute(
        (ConnectionCallback<List<Regla>>)
            con -> {
              aplicarTenant(con, tenantId);
              return consultarPendientes(con, tenantId, cantonNorm, decide, confirmadas);
            });
  }

  /** Prefijo que pide a la IA aplicar la regla solo si el caso cumple sus condiciones. */
  static String prefijoCondicion(String[] condiciones) {
    String palabras =
        Arrays.stream(condiciones)
            .map(c -> c.toLowerCase(Locale.ROOT).replace('_', ' '))
            .collect(Collectors.joining(" o "));
    return "Aplica solo si " + palabras + "; revisa el expediente: si lo muestra, reporta la observación; si no, no la menciones. ";
  }

  private static List<Regla> consultarPendientes(
      Connection con,
      UUID tenantId,
      String cantonNorm,
      String decide,
      List<String> confirmadas)
      throws java.sql.SQLException {
    List<Regla> out = new ArrayList<>();
    try (PreparedStatement ps = con.prepareStatement(SQL_PENDIENTES)) {
      ps.setObject(1, tenantId);
      ps.setString(2, decide);
      ps.setString(3, cantonNorm);
      ps.setArray(4, con.createArrayOf("text", confirmadas.toArray()));
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          String[] conds = (String[]) rs.getArray("condiciones").getArray();
          out.add(
              new Regla(
                  rs.getString("codigo"),
                  prefijoCondicion(conds) + rs.getString("texto"),
                  rs.getString("severidad_base")));
        }
      }
    }
    return out;
  }

  /**
   * Reglas que aplican al caso; {@code soloActivas=false} incluye las inactivas. Sin @Transactional
   * propio: lo envuelve {@link #activas} en producción y la transacción del test en el test de BD.
   */
  List<Regla> reglasAplicables(
      UUID tenantId,
      String producto,
      String cantonNorm,
      String decide,
      Collection<String> condiciones,
      boolean soloActivas) {
    List<String> conds = List.copyOf(condiciones);
    return jdbc.execute(
        (ConnectionCallback<List<Regla>>)
            con -> {
              aplicarTenant(con, tenantId);
              return consultar(con, tenantId, producto, cantonNorm, decide, conds, soloActivas);
            });
  }

  private static void aplicarTenant(Connection con, UUID tenantId) throws java.sql.SQLException {
    try (PreparedStatement set =
        con.prepareStatement("SELECT set_config('app.current_tenant_id', ?, true)")) {
      set.setString(1, tenantId.toString());
      set.execute();
    }
  }

  private static List<Regla> consultar(
      Connection con,
      UUID tenantId,
      String producto,
      String cantonNorm,
      String decide,
      List<String> condiciones,
      boolean soloActivas)
      throws java.sql.SQLException {
    List<Regla> out = new ArrayList<>();
    try (PreparedStatement ps = con.prepareStatement(SQL)) {
      ps.setObject(1, tenantId);
      ps.setBoolean(2, soloActivas);
      ps.setString(3, decide);
      ps.setString(4, cantonNorm);
      ps.setString(5, producto);
      ps.setArray(6, con.createArrayOf("text", condiciones.toArray()));
      try (ResultSet rs = ps.executeQuery()) {
        while (rs.next()) {
          out.add(
              new Regla(
                  rs.getString("codigo"), rs.getString("texto"), rs.getString("severidad_base")));
        }
      }
    }
    return out;
  }
}
