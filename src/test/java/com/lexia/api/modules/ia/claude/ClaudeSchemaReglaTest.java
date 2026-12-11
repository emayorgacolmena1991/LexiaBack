package com.lexia.api.modules.ia.claude;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.withSettings;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

/** Ajuste 2: en el schema del dictamen, `regla` es obligatoria y solo admite R01–R18 u OTRA. */
class ClaudeSchemaReglaTest {

  @Test
  void reglaEsObligatoriaConEnumR01aR18OOtra() throws Exception {
    JsonNode schema = schemaDictamen();
    JsonNode item = schema.at("/properties/observaciones/items");

    JsonNode regla = item.at("/properties/regla");
    assertEquals("string", regla.path("type").asText());
    List<String> codigos = valores(regla.path("enum"));
    assertEquals(21, codigos.size());
    assertEquals("R01", codigos.get(0));
    assertEquals("R20", codigos.get(19));
    assertEquals("OTRA", codigos.get(20));

    assertTrue(valores(item.path("required")).contains("regla"));
  }

  @Test
  void tipoEsObligatorioConEnumFaltanteFondoFormatoVigencia() throws Exception {
    JsonNode item = schemaDictamen().at("/properties/observaciones/items");

    assertEquals(List.of("FALTANTE", "FONDO", "FORMATO", "VIGENCIA"),
        valores(item.at("/properties/tipo/enum")));
    assertTrue(valores(item.path("required")).contains("tipo"));
  }

  private static List<String> valores(JsonNode arreglo) {
    List<String> out = new ArrayList<>();
    arreglo.forEach(n -> out.add(n.asText()));
    return out;
  }

  private static JsonNode schemaDictamen() throws Exception {
    ClaudeAnalysisService svc =
        mock(ClaudeAnalysisService.class, withSettings().defaultAnswer(CALLS_REAL_METHODS));
    ReflectionTestUtils.setField(svc, "objectMapper", new ObjectMapper());
    Method m = ClaudeAnalysisService.class.getDeclaredMethod("schemaDictamen");
    m.setAccessible(true);
    ObjectNode node = (ObjectNode) m.invoke(svc);
    return node;
  }
}
