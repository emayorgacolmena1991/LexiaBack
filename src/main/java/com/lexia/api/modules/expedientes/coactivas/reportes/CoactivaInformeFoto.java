package com.lexia.api.modules.expedientes.coactivas.reportes;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizExcel.Fila;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Filas de BASE GENERAL a JSON y de vuelta, para la foto de cada oficina del informe mensual. Los
 * campos {@code Object} de {@link Fila} conservan su tipo: fecha como {@code {"f":"AAAA-MM-DD"}},
 * entero como número y texto como texto.
 */
final class CoactivaInformeFoto {

  private static final ObjectMapper JSON = new ObjectMapper();

  private CoactivaInformeFoto() {}

  static String escribir(List<Fila> filas) {
    ArrayNode arr = JSON.createArrayNode();
    for (Fila f : filas) {
      ObjectNode n = arr.addObject();
      n.put("operacion", f.operacion());
      valor(n, "zonal", f.zonal());
      n.put("oficina", f.oficina());
      n.put("uec", f.uec());
      n.put("cliente", f.cliente());
      n.put("delegado", f.delegado());
      n.put("abogado", f.abogado());
      n.put("juicio", f.juicio());
      n.put("etapa", f.etapa());
      fecha(n, "ultimaActuacion", f.ultimaActuacion());
      fecha(n, "citacion", f.citacion());
      fecha(n, "providenciaMedidas", f.providenciaMedidas());
      n.put("convenio", f.convenio());
      n.put("observaciones", f.observaciones());
      n.put("etapaAnterior", f.etapaAnterior());
      fecha(n, "fechaCambioEtapa", f.fechaCambioEtapa());
      valor(n, "autoPago", f.autoPago());
      valor(n, "fechaConvenio", f.fechaConvenio());
      valor(n, "resolucionConvenio", f.resolucionConvenio());
      valor(n, "cuotasConvenio", f.cuotasConvenio());
      ArrayNode ia = n.putArray("columnasIa");
      if (f.columnasIa() != null) {
        f.columnasIa().forEach(ia::add);
      }
      if (f.oficios() != null) {
        ObjectNode oficios = n.putObject("oficios");
        f.oficios().forEach((col, v) -> valor(oficios, String.valueOf(col), v));
      }
    }
    try {
      return JSON.writeValueAsString(arr);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("No se pudo guardar la foto del informe", ex);
    }
  }

  static List<Fila> leer(String json) {
    JsonNode arr;
    try {
      arr = JSON.readTree(json == null || json.isBlank() ? "[]" : json);
    } catch (JsonProcessingException ex) {
      throw new IllegalStateException("La foto del informe está dañada", ex);
    }
    List<Fila> filas = new ArrayList<>();
    for (JsonNode n : arr) {
      Set<Integer> ia = new LinkedHashSet<>();
      n.path("columnasIa").forEach(c -> ia.add(c.asInt()));
      // Fotos anteriores a la fase 2 no traen la clave «oficios»: null = actualizar para verlos.
      Map<Integer, Object> oficios = null;
      if (n.has("oficios")) {
        Map<Integer, Object> mapa = new LinkedHashMap<>();
        n.get("oficios").fields().forEachRemaining(e -> mapa.put(Integer.valueOf(e.getKey()), valor(e.getValue())));
        oficios = mapa;
      }
      filas.add(
          new Fila(
              texto(n, "operacion"),
              valor(n.get("zonal")),
              texto(n, "oficina"),
              texto(n, "uec"),
              texto(n, "cliente"),
              texto(n, "delegado"),
              texto(n, "abogado"),
              texto(n, "juicio"),
              texto(n, "etapa"),
              fecha(n, "ultimaActuacion"),
              fecha(n, "citacion"),
              fecha(n, "providenciaMedidas"),
              n.path("convenio").asBoolean(false),
              texto(n, "observaciones"),
              texto(n, "etapaAnterior"),
              fecha(n, "fechaCambioEtapa"),
              valor(n.get("autoPago")),
              valor(n.get("fechaConvenio")),
              valor(n.get("resolucionConvenio")),
              valor(n.get("cuotasConvenio")),
              ia,
              oficios));
    }
    return filas;
  }

  private static void fecha(ObjectNode n, String campo, LocalDate valor) {
    n.put(campo, valor == null ? null : valor.toString());
  }

  private static void valor(ObjectNode n, String campo, Object valor) {
    if (valor == null) {
      n.putNull(campo);
    } else if (valor instanceof LocalDate f) {
      n.putObject(campo).put("f", f.toString());
    } else if (valor instanceof Integer i) {
      n.put(campo, i);
    } else {
      n.put(campo, valor.toString());
    }
  }

  private static String texto(JsonNode n, String campo) {
    JsonNode v = n.get(campo);
    return v == null || v.isNull() ? null : v.asText();
  }

  private static LocalDate fecha(JsonNode n, String campo) {
    String v = texto(n, campo);
    return v == null ? null : LocalDate.parse(v);
  }

  private static Object valor(JsonNode v) {
    if (v == null || v.isNull()) {
      return null;
    }
    if (v.isObject() && v.has("f")) {
      return LocalDate.parse(v.get("f").asText());
    }
    if (v.isInt()) {
      return v.asInt();
    }
    return v.asText();
  }
}
