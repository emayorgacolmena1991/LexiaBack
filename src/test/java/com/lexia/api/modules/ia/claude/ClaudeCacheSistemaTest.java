package com.lexia.api.modules.ia.claude;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Fase 8: el system del cotejo va como bloque cacheable (cache_control ephemeral). */
class ClaudeCacheSistemaTest {

  @Test
  void systemDelCotejoEsBloqueCacheable() throws Exception {
    ClaudeAnalysisService svc =
        mock(ClaudeAnalysisService.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));
    ReflectionTestUtils.setField(svc, "objectMapper", new ObjectMapper());
    Method m =
        ClaudeAnalysisService.class.getDeclaredMethod(
            "construirBodyExpedienteCompleto", String.class, String.class, String.class);
    m.setAccessible(true);

    String json = (String) m.invoke(svc, "modelo-x", "PROMPT FIJO", "<expediente_ocr>x</expediente_ocr>");
    JsonNode body = new ObjectMapper().readTree(json);

    assertEquals("text", body.at("/system/0/type").asText());
    assertEquals("PROMPT FIJO", body.at("/system/0/text").asText());
    assertEquals("ephemeral", body.at("/system/0/cache_control/type").asText());
  }
}
