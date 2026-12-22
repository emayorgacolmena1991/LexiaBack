package com.lexia.api.modules.expedientes.coactivas.ia;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CoactivaParejasPersonaTest {

  private static ObjectNode unir(String... bloques) {
    ObjectNode base = null;
    for (String b : bloques) {
      base = CoactivaExpedienteAnalisisWorker.unirDiagnostico(base, b);
    }
    return base;
  }

  private static String bloque(String nombre, String cedula) {
    return "{\"datos_extraidos\":{\"nombre_deudor_principal_2\":"
        + (nombre == null ? "null" : "\"" + nombre + "\"")
        + ",\"cedula_deudor_principal_2\":"
        + (cedula == null ? "null" : "\"" + cedula + "\"")
        + "}}";
  }

  @Test
  void bloquesConOtraPersonaEnElMismoPuestoNoCruzanLaCedula() {
    JsonNode datos = unir(bloque("ALVIA DELGADO SANTA MARIBEL", null), bloque("BALLON DELGADO CINTHIA MARISOL", "1312729427"))
        .get("datos_extraidos");

    assertEquals("ALVIA DELGADO SANTA MARIBEL", datos.get("nombre_deudor_principal_2").asText());
    assertTrue(datos.get("cedula_deudor_principal_2").isNull());
  }

  @Test
  void laMismaPersonaCompletaSuCedulaEnOtroBloque() {
    JsonNode datos = unir(bloque("Alvia Delgado Santa Maribel", null), bloque("ALVIA DELGADO SANTA MARIBEL", "1305131854"))
        .get("datos_extraidos");

    assertEquals("1305131854", datos.get("cedula_deudor_principal_2").asText());
  }

  @Test
  void cedulaSueltaNoSePegaAlNombreDeOtroBloque() {
    JsonNode datos = unir(bloque(null, "1312729427"), bloque("ALVIA DELGADO SANTA MARIBEL", null)).get("datos_extraidos");

    assertEquals("ALVIA DELGADO SANTA MARIBEL", datos.get("nombre_deudor_principal_2").asText());
    assertTrue(datos.get("cedula_deudor_principal_2") == null || datos.get("cedula_deudor_principal_2").isNull());
  }

  @Test
  void enLaFusionConElAnalisisPrevioElNombreNuevoNoHeredaLaCedulaVieja() {
    Map<String, Object> actual = new LinkedHashMap<>();
    actual.put("nombre_garante_solidario_1", "PEREZ JUAN");
    actual.put("cedula_garante_solidario_1", "1700000001");
    Map<String, Object> nuevo = new LinkedHashMap<>();
    nuevo.put("nombre_garante_solidario_1", "LOPEZ MARIA");

    CoactivaParejasPersona.alinear(actual::get, actual::remove, nuevo::get, nuevo::remove, true);
    actual.putAll(nuevo);

    assertEquals("LOPEZ MARIA", actual.get("nombre_garante_solidario_1"));
    assertTrue(actual.get("cedula_garante_solidario_1") == null);
  }
}
