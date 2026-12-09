package com.lexia.api.modules.ia.claude;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.modules.ia.llm.AnalisisDocumentoService.OpcionCondicion;
import com.lexia.api.modules.ia.prompt.ActoVariableCatalog;
import com.lexia.api.modules.ia.prompt.ActoVariableCatalog.ActoVariableSchema;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Claude rechaza temperature, top_p y top_k en claude-sonnet-5 (HTTP 400). Este test captura el
 * body que cada método público envía y verifica que no traiga ningún parámetro de muestreo.
 */
class ClaudeBodySinMuestreoTest {

  private static final ObjectMapper JSON = new ObjectMapper();
  private static final List<String> MUESTREO = List.of("temperature", "top_p", "top_k");

  @Test
  void ningunBodyDeClaudeEnviaParametrosDeMuestreo() throws Exception {
    ActoVariableCatalog actos = mock(ActoVariableCatalog.class);
    when(actos.resolve(anyString(), anyString()))
        .thenReturn(
            new ActoVariableSchema(
                "COMPRAVENTA", "VIV_TERMINADA_PREF", "ESCRITURA", List.of("comprador")));
    Captura claude = new Captura(actos);
    Duration limite = Duration.ofSeconds(5);
    List<OpcionCondicion> opciones = List.of(new OpcionCondicion("C1", "pista"));

    List<Runnable> llamadas =
        List.of(
            () -> claude.clasificarDocumento("texto", List.of("CEDULA"), limite),
            () -> claude.detectarCondiciones("texto", opciones, limite),
            () -> claude.procesarExpedienteCompleto("texto", "sistema"),
            () -> claude.extraerMinutaVivienda("texto", "VIV_TERMINADA_PREF", "ESCRITURA"),
            () -> claude.validarDocumento("sistema", "texto"),
            () -> claude.extraerActaCoactiva("sistema", "texto"),
            () -> claude.diagnosticarCoactiva("sistema", "texto"),
            () -> claude.extraerCapturaBiess("texto"));

    for (Runnable llamada : llamadas) {
      int antes = claude.bodies.size();
      try {
        llamada.run();
      } catch (CorteTrasBody corte) {
        // esperado: el body ya quedó capturado
      }
      assertEquals(antes + 1, claude.bodies.size(), "el método no llegó a enviar un body");
    }

    for (String body : claude.bodies) {
      JsonNode json = JSON.readTree(body);
      for (String parametro : MUESTREO) {
        assertFalse(json.has(parametro), "body de Claude con " + parametro + ": " + body);
      }
    }
  }

  /** Corta el flujo después de construir el body. Error y no Exception: los catch de reintento no lo tragan. */
  private static final class CorteTrasBody extends Error {
    CorteTrasBody() {
      super(null, null, false, false);
    }
  }

  private static final class Captura extends ClaudeAnalysisService {
    final List<String> bodies = new ArrayList<>();

    Captura(ActoVariableCatalog actos) {
      super("test-key", "claude-sonnet-5", "", JSON, actos);
    }

    @Override
    protected HttpResponse<String> enviar(String body, Duration limite) {
      bodies.add(body);
      throw new CorteTrasBody();
    }
  }
}
