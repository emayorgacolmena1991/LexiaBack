package com.lexia.api.modules.ia.llm;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.config.EnvFileLoader;
import com.lexia.api.modules.ia.llm.AnalisisDocumentoService.ExtraccionExpedienteCompleto;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Evaluación del cotejo IA con casos ficticios en src/test/resources/cotejo-eval. Consume IA: solo
 * corre con LEXIA_EVAL=1. Necesita la BD de desarrollo (product_prompt_map) y el proveedor LLM.
 * Escribe target/cotejo-eval.md con errores de API, respuestas no válidas y cobertura/precisión por
 * regla (solo respuestas válidas). Falla si hay algún error HTTP o si no hay respuestas válidas.
 */
@Tag("eval")
@SpringBootTest
@EnabledIfEnvironmentVariable(named = "LEXIA_EVAL", matches = "1")
class CotejoEvalTest {

  static {
    // El main() de la app carga backend/.env; SpringBootTest no lo hace y la contraseña queda vacía.
    EnvFileLoader.loadIfPresent();
  }

  private static final Path RAIZ = Path.of("src/test/resources/cotejo-eval");
  private static final Path SALIDA = Path.of("target/cotejo-eval.md");
  private static final Pattern HTTP_STATUS = Pattern.compile("HTTP (\\d{3})");
  private static final Pattern MENSAJE_API = Pattern.compile("\"message\":\"([^\"]*)\"");

  @Autowired private ExpedienteCompletoLlmService llm;
  @Autowired private ObjectMapper json;

  /**
   * Reglas R01–R17 activas desde un doble en memoria (ReglasCotejoDobleEval): no lee ni activa nada
   * en la BD.
   */
  @MockitoBean private ReglasCotejoService reglas;

  @BeforeEach
  void reglasActivasEnMemoria() {
    when(reglas.activas(any(), any(), any(), anyString(), any()))
        .thenAnswer(
            inv ->
                ReglasCotejoDobleEval.aplicables(
                    inv.getArgument(1), inv.getArgument(3), inv.getArgument(4)));
  }

  /** {@code condiciones}: condiciones confirmadas del caso (opcional). */
  record Esperado(
      String producto, String canton, String estado, List<String> reglas, List<String> condiciones) {}

  /** Error HTTP devuelto por la API del proveedor (sin credenciales: solo status y mensaje). */
  record ErrorApi(String caso, String modo, String http, String mensaje) {}

  @Test
  void evaluaCotejoPorRegla() throws IOException {
    // Por regla: [esperadas, encontradas, emitidas, correctas]; solo respuestas válidas.
    Map<String, int[]> porRegla = new TreeMap<>();
    List<String> filas = new ArrayList<>();
    List<ErrorApi> erroresApi = new ArrayList<>();
    List<String> noValidas = new ArrayList<>();
    int total = 0;
    int validas = 0;
    int estadosOk = 0;
    try (Stream<Path> dirs = Files.list(RAIZ)) {
      for (Path dir : dirs.filter(Files::isDirectory).sorted().toList()) {
        Esperado esp = json.readValue(dir.resolve("esperado.json").toFile(), Esperado.class);
        String ocr = Files.readString(dir.resolve("ocr.txt"));
        String contexto = Files.readString(dir.resolve("contexto.txt"));
        String caso = dir.getFileName().toString();
        // Solo el modo con contexto (única corrida autorizada del eval; el modo sin contexto queda fuera).
        for (String ctx : List.of(contexto)) {
          String modo = ctx.isEmpty() ? "sin contexto" : "con contexto";
          Set<String> condiciones =
              esp.condiciones() == null ? Set.of() : Set.copyOf(esp.condiciones());
          total++;
          ExtraccionExpedienteCompleto ex =
              llm.ejecutar(
                      UUID.fromString("b1000000-0000-7000-8000-000000000001"),
                      ocr,
                      esp.producto(),
                      esp.canton(),
                      ctx,
                      condiciones)
                  .extraccion();
          if (!"OK".equals(ex.estado())) {
            String motivo = ex.motivo() == null ? "" : ex.motivo();
            Matcher http = HTTP_STATUS.matcher(motivo);
            if (http.find()) {
              Matcher msg = MENSAJE_API.matcher(motivo);
              erroresApi.add(
                  new ErrorApi(caso, modo, http.group(1), truncar(msg.find() ? msg.group(1) : motivo)));
            } else {
              noValidas.add(caso + " (" + modo + "): " + truncar(motivo));
            }
            filas.add("| " + caso + " | " + modo + " | ERROR | — |");
            continue;
          }
          validas++;
          ProcesarExpedienteCompletoPayload p = ex.payload();
          String estado = p.dictamen().estado();
          Set<String> emitidas = new LinkedHashSet<>();
          for (ProcesarExpedienteCompletoPayload.Observacion o : p.dictamen().observaciones()) {
            if (o.codigo() != null && o.codigo().matches("R\\d{2}")) {
              emitidas.add(o.codigo());
            }
          }
          if (esp.estado().equals(estado)) {
            estadosOk++;
          }
          for (String r : esp.reglas()) {
            int[] c = porRegla.computeIfAbsent(r, k -> new int[4]);
            c[0]++;
            if (emitidas.contains(r)) {
              c[1]++;
            }
          }
          for (String r : emitidas) {
            int[] c = porRegla.computeIfAbsent(r, k -> new int[4]);
            c[2]++;
            if (esp.reglas().contains(r)) {
              c[3]++;
            }
          }
          filas.add("| " + caso + " | " + modo + " | " + estado + " | " + emitidas + " |");
        }
      }
    }
    StringBuilder md = new StringBuilder("# Cotejo IA: evaluación\n\n");
    md.append("Llamadas: ").append(total)
        .append(" · Respuestas válidas: ").append(validas)
        .append(" · Errores HTTP de API: ").append(erroresApi.size())
        .append(" · Respuestas no válidas (sin HTTP): ").append(noValidas.size()).append("\n\n");
    md.append("## Errores de API\n\n| Caso | Modo | HTTP | Mensaje |\n|---|---|---|---|\n");
    erroresApi.forEach(
        e -> md.append("| ").append(e.caso()).append(" | ").append(e.modo())
            .append(" | ").append(e.http()).append(" | ").append(e.mensaje()).append(" |\n"));
    md.append("\n## Respuestas no válidas (sin HTTP)\n\n");
    noValidas.forEach(n -> md.append("- ").append(n).append("\n"));
    md.append("\n## Resultados de cotejo (solo respuestas válidas)\n\n");
    md.append("Estado correcto: ").append(estadosOk).append(" / ").append(validas).append("\n\n");
    md.append("| Regla | Cobertura (encontradas/esperadas) | Precisión (correctas/emitidas) |\n");
    md.append("|---|---|---|\n");
    for (Map.Entry<String, int[]> e : porRegla.entrySet()) {
      int[] c = e.getValue();
      md.append("| ").append(e.getKey())
          .append(" | ").append(c[1]).append("/").append(c[0])
          .append(" | ").append(c[3]).append("/").append(c[2]).append(" |\n");
    }
    md.append("\n| Caso | Modo | Estado | Reglas emitidas |\n|---|---|---|---|\n");
    filas.forEach(f -> md.append(f).append("\n"));
    Files.createDirectories(SALIDA.getParent());
    Files.writeString(SALIDA, md.toString());

    assertTrue(
        erroresApi.isEmpty(),
        "Errores HTTP de la API en " + erroresApi.size() + " llamadas (ver " + SALIDA + ")");
    assertTrue(validas > 0, "0 respuestas válidas de " + total + " llamadas");
  }

  private static String truncar(String s) {
    return s.length() <= 180 ? s : s.substring(0, 180) + "…";
  }
}
