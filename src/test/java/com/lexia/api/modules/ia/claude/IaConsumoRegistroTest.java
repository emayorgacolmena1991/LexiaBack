package com.lexia.api.modules.ia.claude;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class IaConsumoRegistroTest {

  private static final ObjectMapper JSON = new ObjectMapper();

  @Test
  void leeTokensCacheEtapaYModeloDeLaRespuesta() {
    String req = "{\"model\":\"claude-haiku-5-5\",\"tools\":[{\"name\":\"clasificar_documento\"}]}";
    String res =
        "{\"model\":\"claude-haiku-5-5-20260101\",\"usage\":{\"input_tokens\":120,"
            + "\"output_tokens\":30,\"cache_creation_input_tokens\":500,\"cache_read_input_tokens\":900}}";

    Optional<IaConsumoRegistro> r = IaConsumoRegistro.desde(JSON, req, res);

    assertTrue(r.isPresent());
    assertEquals("clasificar_documento", r.get().etapa());
    assertEquals("claude-haiku-5-5-20260101", r.get().modelo());
    assertEquals(120, r.get().promptTokens());
    assertEquals(30, r.get().completionTokens());
    assertEquals(500, r.get().cacheCreacionTokens());
    assertEquals(900, r.get().cacheLecturaTokens());
  }

  @Test
  void respuestaSinUsageNoRegistra() {
    assertEquals(
        Optional.empty(),
        IaConsumoRegistro.desde(JSON, "{\"model\":\"x\"}", "{\"type\":\"error\"}"));
  }

  @Test
  void etapaSeTrunca() {
    String tool = "x".repeat(60);
    Optional<IaConsumoRegistro> r =
        IaConsumoRegistro.desde(
            JSON,
            "{\"tools\":[{\"name\":\"" + tool + "\"}]}",
            "{\"usage\":{\"input_tokens\":1,\"output_tokens\":1}}");
    assertEquals(IaConsumoRegistro.ETAPA_MAX, r.get().etapa().length());
  }
}
