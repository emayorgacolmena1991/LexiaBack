package com.lexia.api.modules.ia.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.config.EnvFileLoader;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * Lectura contra la BD de desarrollo con el tenant de pruebas. Solo SELECT: la clase corre
 * {@code @Transactional}, así que cualquier escritura por error se revierte al terminar. No activa
 * reglas ni toca datos de negocio.
 */
@Tag("db")
@SpringBootTest
@Transactional
class ReglasCotejoServiceDbTest {

  static {
    // El main() de la app carga backend/.env; SpringBootTest no lo hace y la contraseña queda vacía.
    EnvFileLoader.loadIfPresent();
  }

  private static final UUID TENANT_PRUEBAS =
      UUID.fromString("b1000000-0000-7000-8000-000000000001");

  @Autowired private ReglasCotejoService reglas;
  @Autowired private JdbcTemplate jdbc;

  @BeforeEach
  void autenticarTenantDePruebas() {
    AuthContext.set(
        new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(), TENANT_PRUEBAS, UUID.randomUUID()));
    // Transaction-local: vale para las consultas de esta prueba, dentro de su transacción.
    jdbc.queryForObject(
        "SELECT set_config('app.current_tenant_id', ?, true)",
        String.class,
        TENANT_PRUEBAS.toString());
    // Dentro de la transacción de la prueba (se revierte): no depende de lo que el piloto activó.
    jdbc.update("UPDATE app.regla_cotejo SET activa = FALSE WHERE tenant_id = ?", TENANT_PRUEBAS);
  }

  @AfterEach
  void limpiarAutenticacion() {
    AuthContext.clear();
  }

  @Test
  void laSemillaTrae17ReglasYDesactivadasNoHayActivas() {
    UUID tenant = AuthContext.require().tenantId();

    List<String> codigos =
        jdbc.queryForList(
            "SELECT codigo FROM app.regla_cotejo WHERE tenant_id = ? ORDER BY codigo",
            String.class,
            tenant);
    Integer activas =
        jdbc.queryForObject(
            "SELECT count(*) FROM app.regla_cotejo WHERE tenant_id = ? AND activa",
            Integer.class,
            tenant);

    assertTrue(
        codigos.containsAll(
            IntStream.rangeClosed(1, 17).mapToObj(i -> String.format("R%02d", i)).toList()),
        codigos.toString());
    assertEquals(0, activas);
  }

  @Test
  void activasNoDevuelveReglasMientrasEstanInactivas() {
    UUID tenant = AuthContext.require().tenantId();

    for (String decide : List.of("IA", "JAVA", "MIXTA")) {
      assertTrue(
          reglas
              .activas(tenant, "VIV_HIPOTECADA_BIESS", "Guayaquil", decide, Set.of("PROPIEDAD_HORIZONTAL"))
              .isEmpty(),
          decide);
    }
  }

  @Test
  void filtroProductoOCondicionAplicaComoEspecifica() {
    UUID tenant = AuthContext.require().tenantId();

    // R13: por producto (VIV_HIPOTECADA_BIESS).
    assertTrue(codigos(tenant, "VIV_HIPOTECADA_BIESS", Set.of()).contains("R13"));
    assertFalse(codigos(tenant, "VIV_TERMINADA_IND", Set.of()).contains("R13"));

    // R08: solo por condición (PROPIEDAD_HORIZONTAL); productos vacío.
    assertFalse(codigos(tenant, "VIV_TERMINADA_IND", Set.of()).contains("R08"));
    assertTrue(codigos(tenant, "VIV_TERMINADA_IND", Set.of("PROPIEDAD_HORIZONTAL")).contains("R08"));

    // R09: producto VIV_TERMINADA_COMPANIA o condición COMPANIA_VENDEDORA.
    assertTrue(codigos(tenant, "VIV_TERMINADA_COMPANIA", Set.of()).contains("R09"));
    assertTrue(codigos(tenant, "VIV_TERMINADA_IND", Set.of("COMPANIA_VENDEDORA")).contains("R09"));
    assertFalse(codigos(tenant, "VIV_TERMINADA_IND", Set.of()).contains("R09"));
  }

  @Test
  void historiaDominioDeGuayaquilTiene90Dias() {
    UUID tenant = AuthContext.require().tenantId();

    List<Integer> dias =
        jdbc.queryForList(
            "SELECT max_validity_days FROM app.document_requirement"
                + " WHERE tenant_id = ? AND document_type_code = 'HISTORIA_DOMINIO' AND canton = 'GUAYAQUIL'",
            Integer.class,
            tenant);

    assertFalse(dias.isEmpty(), "sin filas HISTORIA_DOMINIO para GUAYAQUIL");
    assertTrue(dias.stream().allMatch(d -> d == 90), dias.toString());
  }

  /** Reglas IA aplicables, incluidas las inactivas (predicado de aplicabilidad sin el filtro activa). */
  private List<String> codigos(UUID tenant, String producto, Set<String> condiciones) {
    return reglas
        .reglasAplicables(tenant, producto, "GUAYAQUIL", "IA", condiciones, false)
        .stream()
        .map(ReglasCotejoService.Regla::codigo)
        .toList();
  }
}
