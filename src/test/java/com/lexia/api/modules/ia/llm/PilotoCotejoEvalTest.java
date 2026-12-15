package com.lexia.api.modules.ia.llm;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.config.EnvFileLoader;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.escrituracion.core.IaAnalysisDtos.AnalysisRequestDTO;
import com.lexia.api.modules.expedientes.escrituracion.core.IaAnalysisService;
import com.lexia.api.modules.expedientes.escrituracion.core.ProcesarExpedienteCompletoResult;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Observacion;
import com.lexia.api.modules.tenancy.TenantContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.yaml.snakeyaml.Yaml;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Banco de pruebas del cotejo IA con los casos del piloto. Consume IA: solo corre con LEXIA_PILOTO=1.
 *
 * <p>Ejecuta el mismo camino que "Reanalizar con IA" dentro de una transacción que se revierte
 * (rollback), así que no deja escrituras. Cuenta filas de document, title_observation y
 * expediente_condicion antes y después de cada caso; si cambian, falla. Salida solo en
 * target/piloto/ronda-N/ (N = LEXIA_PILOTO_RONDA, por defecto 1). Compara con
 * src/test/resources/cotejo-piloto/esperados.yaml.
 */
@Tag("piloto")
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "LEXIA_PILOTO", matches = "1")
class PilotoCotejoEvalTest {

  static {
    // El main() de la app carga backend/.env; SpringBootTest no lo hace y la contraseña queda vacía.
    EnvFileLoader.loadIfPresent();
  }

  private static final UUID TENANT = UUID.fromString("b1000000-0000-7000-8000-000000000001");
  private static final Path ESPERADOS = Path.of("src/test/resources/cotejo-piloto/esperados.yaml");
  private static final Pattern TOKENS =
      Pattern.compile("entrada=(\\d+) salida=(\\d+) creacion=(\\d+) lectura=(\\d+)");
  private static final Map<String, String> ESTADOS =
      Map.of(
          "APPROVED", "APROBADO",
          "WITH_OBSERVATIONS", "CON_OBSERVACIONES",
          "REJECTED", "RECHAZADO");

  @Autowired private IaAnalysisService analisis;
  @Autowired private JdbcTemplate jdbc;
  @Autowired private PlatformTransactionManager transacciones;
  @Autowired private ObjectMapper json;
  @MockitoBean private AuthorizationService authorization;

  @Test
  @SuppressWarnings("unchecked")
  void correPilotoYCompara() throws Exception {
    int ronda = Integer.parseInt(System.getenv().getOrDefault("LEXIA_PILOTO_RONDA", "1"));
    Path dir = Path.of("target/piloto/ronda-" + ronda);
    Files.createDirectories(dir);
    Map<String, Object> raiz = new Yaml().load(Files.newInputStream(ESPERADOS));
    List<Map<String, Object>> casos = (List<Map<String, Object>>) raiz.get("casos");

    Logger logClaude =
        (Logger) LoggerFactory.getLogger("com.lexia.api.modules.ia.claude.ClaudeAnalysisService");
    ListAppender<ILoggingEvent> tokens = new ListAppender<>();
    tokens.start();
    logClaude.addAppender(tokens);

    List<String> resumen = new ArrayList<>();
    resumen.add("| caso | criterio | resultado | detalle |");
    resumen.add("|---|---|---|---|");
    int total = 0;
    int ok = 0;
    long entrada = 0;
    long salida = 0;
    long lectura = 0;
    try {
      Set<String> filtro = filtroCasos();
      for (Map<String, Object> caso : casos) {
        String id = (String) caso.get("id");
        if (filtro != null && !filtro.contains(id)) {
          continue;
        }
        UUID expediente = UUID.fromString((String) caso.get("expediente"));
        Map<String, Long> antes = conteos(expediente);
        tokens.list.clear();

        ProcesarExpedienteCompletoResult res = ejecutarConReintento(expediente);

        Map<String, Long> despues = conteos(expediente);
        if (!antes.equals(despues)) {
          throw new AssertionError(
              "Los conteos de BD cambiaron en " + id + ": " + antes + " -> " + despues);
        }
        long[] t = tokensDe(tokens.list);
        entrada += t[0];
        salida += t[1];
        lectura += t[3];

        List<Observacion> obs = res.dictamen().observaciones();
        String estado = ESTADOS.getOrDefault(res.dictamen().estado(), res.dictamen().estado());
        List<String[]> filas = new ArrayList<>();

        for (Map<String, Object> c : lista(caso.get("debe"))) {
          filas.add(criterio(id, "debe " + c, cumpleDebe(obs, c)));
        }
        for (Map<String, Object> c : lista(caso.get("no_debe"))) {
          boolean aparece = obs.stream().anyMatch(o -> coincide(o, c));
          filas.add(criterio(id, "no_debe " + c, !aparece));
        }
        List<String> estados = (List<String>) caso.get("estado");
        filas.add(criterio(id, "estado " + estados, estados.contains(estado)));
        int dup = duplicados(obs);
        filas.add(criterio(id, "max_duplicados 0", dup == 0));

        for (String[] f : filas) {
          total++;
          if ("OK".equals(f[2])) {
            ok++;
          }
          resumen.add("| " + f[0] + " | " + f[1] + " | " + f[2] + " | " + f[3] + " |");
        }

        Map<String, Object> salidaCaso = new LinkedHashMap<>();
        salidaCaso.put("caso", id);
        salidaCaso.put("estado", estado);
        salidaCaso.put("tokens", Map.of("entrada", t[0], "salida", t[1], "lectura", t[3]));
        salidaCaso.put("observaciones", obs.stream().map(PilotoCotejoEvalTest::aMapa).toList());
        json.writerWithDefaultPrettyPrinter().writeValue(dir.resolve(id + ".json").toFile(), salidaCaso);
      }
    } finally {
      logClaude.detachAppender(tokens);
    }

    resumen.add("");
    resumen.add("Total: " + ok + "/" + total + " criterios OK.");
    resumen.add(
        "Tokens: entrada="
            + entrada
            + " salida="
            + salida
            + " cache_read="
            + lectura
            + " (ronda "
            + ronda
            + ").");
    Files.write(dir.resolve("resumen.md"), resumen);
    System.out.println("PILOTO ronda " + ronda + ": " + ok + "/" + total + " OK -> " + dir);
    assertTrue(ok == total, "Criterios que fallan: " + (total - ok) + " de " + total);
  }

  /** LEXIA_PILOTO_CASOS=caso1,caso6 limita la ronda a esos casos; vacío = todos. */
  private static Set<String> filtroCasos() {
    String v = System.getenv("LEXIA_PILOTO_CASOS");
    return v == null || v.isBlank() ? null : Set.of(v.split("\\s*,\\s*"));
  }

  private ProcesarExpedienteCompletoResult ejecutarConReintento(UUID expediente) {
    try {
      return correr(expediente);
    } catch (RuntimeException primera) {
      // Un reintento por error de API; si vuelve a fallar, el banco se detiene.
      return correr(expediente);
    }
  }

  private ProcesarExpedienteCompletoResult correr(UUID expediente) {
    return enTransaccion(
        () -> analisis.analizarExpedienteConPromptProducto(
            expediente, new AnalysisRequestDTO(true, null, List.of())),
        true);
  }

  private Map<String, Long> conteos(UUID expediente) {
    return enTransaccion(
        () -> {
          Map<String, Long> c = new LinkedHashMap<>();
          c.put("document", contar("SELECT count(*) FROM app.document WHERE case_id = ?", expediente));
          c.put(
              "title_observation",
              contar(
                  "SELECT count(*) FROM app.title_observation o"
                      + " JOIN app.title_study s ON s.id = o.title_study_id"
                      + " JOIN app.writing_file w ON w.id = s.writing_file_id"
                      + " WHERE w.case_id = ?",
                  expediente));
          c.put(
              "expediente_condicion",
              contar("SELECT count(*) FROM app.expediente_condicion WHERE expediente_id = ?", expediente));
          return c;
        },
        true);
  }

  private long contar(String sql, UUID expediente) {
    Long n = jdbc.queryForObject(sql, Long.class, expediente);
    return n == null ? 0 : n;
  }

  /** Ejecuta con tenant y sesión del piloto; {@code revertir} deja la transacción sin efecto. */
  private <T> T enTransaccion(Supplier<T> trabajo, boolean revertir) {
    return new TransactionTemplate(transacciones)
        .execute(
            st -> {
              AuthContext.set(
                  new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(), TENANT, UUID.randomUUID()));
              TenantContext.setTenantId(TENANT);
              try {
                jdbc.queryForObject(
                    "SELECT set_config('app.current_tenant_id', ?, true)", String.class, TENANT.toString());
                T r = trabajo.get();
                if (revertir) {
                  st.setRollbackOnly();
                }
                return r;
              } finally {
                TenantContext.clear();
                AuthContext.clear();
              }
            });
  }

  private static long[] tokensDe(List<ILoggingEvent> eventos) {
    long[] t = new long[4];
    for (ILoggingEvent e : eventos) {
      Matcher m = TOKENS.matcher(e.getFormattedMessage());
      if (m.find()) {
        for (int i = 0; i < 4; i++) {
          t[i] += Long.parseLong(m.group(i + 1));
        }
      }
    }
    return t;
  }

  @SuppressWarnings("unchecked")
  private static List<Map<String, Object>> lista(Object o) {
    return o == null ? List.of() : (List<Map<String, Object>>) o;
  }

  private static String[] criterio(String caso, String nombre, boolean cumple) {
    return new String[] {caso, nombre, cumple ? "OK" : "FALLA", cumple ? "" : "no cumple"};
  }

  /** {@code any: [c1, c2]} cumple si cumple cualquiera de sus criterios; si no, el criterio directo. */
  @SuppressWarnings("unchecked")
  static boolean cumpleDebe(List<Observacion> obs, Map<String, Object> c) {
    if (c.containsKey("any")) {
      for (Map<String, Object> alt : (List<Map<String, Object>>) c.get("any")) {
        if (obs.stream().anyMatch(o -> coincide(o, alt))) {
          return true;
        }
      }
      return false;
    }
    return obs.stream().anyMatch(o -> coincide(o, c));
  }

  /** Una observación cumple el criterio si coincide en todos los campos indicados. */
  @SuppressWarnings("unchecked")
  static boolean coincide(Observacion o, Map<String, Object> c) {
    if (c.containsKey("regla") && !Objects.equals(c.get("regla"), o.regla())) {
      return false;
    }
    if (c.containsKey("tipo") && !Objects.equals(c.get("tipo"), o.tipo())) {
      return false;
    }
    if (c.containsKey("severidad") && !Objects.equals(c.get("severidad"), o.severidad())) {
      return false;
    }
    if (c.containsKey("contiene")) {
      String texto = normalizar(textoDe(o));
      for (String palabra : (List<String>) c.get("contiene")) {
        if (!texto.contains(normalizar(palabra))) {
          return false;
        }
      }
    }
    return true;
  }

  private static String textoDe(Observacion o) {
    return String.join(
        " ",
        Objects.toString(o.codigo(), ""),
        Objects.toString(o.tipoDocumentoFaltante(), ""),
        Objects.toString(o.regla(), ""),
        Objects.toString(o.mensaje(), ""),
        Objects.toString(o.evidencia(), ""));
  }

  /** Duplicado: misma faltante o misma regla con la misma evidencia. */
  private static int duplicados(List<Observacion> obs) {
    Set<String> claves = new HashSet<>();
    int repetidas = 0;
    for (Observacion o : obs) {
      String clave =
          normalizar(
              Objects.toString(o.codigo(), "")
                  + "|" + Objects.toString(o.tipoDocumentoFaltante(), "")
                  + "|" + Objects.toString(o.regla(), "")
                  + "|" + Objects.toString(o.evidencia(), ""));
      if (!claves.add(clave)) {
        repetidas++;
      }
    }
    return repetidas;
  }

  private static Map<String, Object> aMapa(Observacion o) {
    Map<String, Object> m = new LinkedHashMap<>();
    m.put("codigo", o.codigo());
    m.put("severidad", o.severidad());
    m.put("tipo", o.tipo());
    m.put("regla", o.regla());
    m.put("tipoDocumentoFaltante", o.tipoDocumentoFaltante());
    m.put("mensaje", o.mensaje());
    m.put("evidencia", o.evidencia());
    m.put("requiereRevision", o.requiereRevision());
    return m;
  }

  private static String normalizar(String s) {
    return Normalizer.normalize(s, Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .toLowerCase(Locale.ROOT);
  }
}
