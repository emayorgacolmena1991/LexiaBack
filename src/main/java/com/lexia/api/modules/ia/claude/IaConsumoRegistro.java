package com.lexia.api.modules.ia.claude;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.util.Optional;

/** Consumo de una llamada a Claude, leído de la respuesta (bloque {@code usage}). */
record IaConsumoRegistro(
    String etapa,
    String modelo,
    int promptTokens,
    int completionTokens,
    int cacheCreacionTokens,
    int cacheLecturaTokens) {

  static final int ETAPA_MAX = 32;

  /** Vacío si la respuesta no trae {@code usage} (p. ej. error HTTP). */
  static Optional<IaConsumoRegistro> desde(ObjectMapper json, String requestBody, String responseBody) {
    try {
      JsonNode raiz = json.readTree(responseBody);
      JsonNode usage = raiz.path("usage");
      if (!usage.isObject()) {
        return Optional.empty();
      }
      JsonNode peticion = json.readTree(requestBody);
      String tool = peticion.path("tools").path(0).path("name").asText("");
      String etapa = (tool.isEmpty() ? "sin_tool" : tool);
      if (etapa.length() > ETAPA_MAX) {
        etapa = etapa.substring(0, ETAPA_MAX);
      }
      String modelo = raiz.path("model").asText(peticion.path("model").asText("desconocido"));
      return Optional.of(
          new IaConsumoRegistro(
              etapa,
              modelo,
              usage.path("input_tokens").asInt(0),
              usage.path("output_tokens").asInt(0),
              usage.path("cache_creation_input_tokens").asInt(0),
              usage.path("cache_read_input_tokens").asInt(0)));
    } catch (IOException | RuntimeException ex) {
      return Optional.empty();
    }
  }
}
