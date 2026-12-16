package com.lexia.api.modules.expedientes.escrituracion.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.lexia.api.config.EnvFileLoader;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Dictamen;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Observacion;
import com.lexia.api.modules.tenancy.TenantContext;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;

/**
 * VIV_TERMINADA_IND con solo cédula e historia de dominio: un FALTANTE MEDIUM de origen JAVA por cada
 * obligatorio sin documento. Requisitos reales de BD (sin IA). Solo lectura: {@code @Transactional}.
 */
@Tag("db")
@SpringBootTest
@Transactional
class CotejoFaltantesIntegracionTest {

  static {
    // El main() de la app carga backend/.env; SpringBootTest no lo hace y la contraseña queda vacía.
    EnvFileLoader.loadIfPresent();
  }

  private static final UUID TENANT_PRUEBAS =
      UUID.fromString("b1000000-0000-7000-8000-000000000001");
  private static final String PRODUCTO = "VIV_TERMINADA_IND";
  private static final String CANTON = "GUAYAQUIL";

  @Autowired private RequisitosService requisitos;
  @Autowired private JdbcTemplate jdbc;

  @BeforeEach
  void autenticarTenantDePruebas() {
    AuthContext.set(
        new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(), TENANT_PRUEBAS, UUID.randomUUID()));
    TenantContext.setTenantId(TENANT_PRUEBAS);
    jdbc.queryForObject(
        "SELECT set_config('app.current_tenant_id', ?, true)",
        String.class,
        TENANT_PRUEBAS.toString());
  }

  @AfterEach
  void limpiarAutenticacion() {
    TenantContext.clear();
    AuthContext.clear();
  }

  @Test
  void faltaCadaObligatorioSinDocumentoComoFaltanteMediumJava() {
    Set<String> presentes = Set.of("CEDULA", "HISTORIA_DOMINIO");

    List<RequisitoAplicable> faltantes =
        requisitos.resolverExpediente(TENANT_PRUEBAS, null, PRODUCTO, CANTON)
            .obligatoriosSinDocumento(presentes);
    Set<String> esperados =
        faltantes.stream().map(RequisitoAplicable::tipo).collect(Collectors.toSet());
    assertFalse(esperados.isEmpty(), "VIV_TERMINADA_IND debe tener obligatorios sin cubrir");
    assertFalse(esperados.contains("CEDULA"));
    assertFalse(esperados.contains("HISTORIA_DOMINIO"));

    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT_PRUEBAS, new Dictamen("APPROVED", "r", List.of()), "", List.of(), faltantes);

    List<Observacion> obs = r.javaObservaciones();
    assertEquals(esperados.size(), obs.size());
    for (Observacion o : obs) {
      assertEquals(Observacion.TIPO_FALTANTE, o.tipo());
      assertEquals("MEDIUM", o.severidad());
    }
    assertEquals(
        esperados,
        obs.stream().map(Observacion::tipoDocumentoFaltante).collect(Collectors.toSet()));
    assertEquals("WITH_OBSERVATIONS", r.dictamen().estado());
  }
}
