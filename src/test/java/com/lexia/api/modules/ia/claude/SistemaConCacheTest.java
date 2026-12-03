package com.lexia.api.modules.ia.claude;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.junit.jupiter.api.Test;

class SistemaConCacheTest {

  @Test
  void elPromptVaComoBloqueConCacheControlEfimero() {
    ArrayNode system = ClaudeAnalysisService.sistemaConCache(new ObjectMapper(), "prompt del producto");

    assertEquals(1, system.size());
    assertEquals("text", system.get(0).get("type").asText());
    assertEquals("prompt del producto", system.get(0).get("text").asText());
    assertEquals("ephemeral", system.get(0).get("cache_control").get("type").asText());
  }
}
