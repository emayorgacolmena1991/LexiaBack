package com.lexia.api.modules.expedientes.minutas;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Valores canónicos del inmueble con su documento fuente. Orden de búsqueda: historia de dominio,
 * escritura antecedente y avalúo. Si dos documentos dan valores distintos, gana el de mayor
 * prioridad y se deja observación. Solo lee; no escribe en la base.
 */
final class InmuebleCanonico {

  /** Claves de {@code datosClave} que se resuelven (mismos nombres que el catálogo de variables). */
  static final List<String> CAMPOS =
      List.of(
          "canton_inmueble",
          "parroquia_inmueble",
          "provincia_inmueble",
          "lindero_norte",
          "lindero_sur",
          "lindero_este",
          "lindero_oeste",
          "superficie_m2",
          "descripcion_inmuebles_antecedentes",
          "descripcion_inmueble_hipoteca");

  private InmuebleCanonico() {}

  /** Documento con sus claves extraídas. Solo los de rango conocido participan. */
  record Fuente(String tipoDocumento, String documentoId, Map<String, String> datos) {}

  record Valor(String valor, String fuenteDocumentoId) {}

  record Resultado(Map<String, Valor> campos, List<String> observaciones) {}

  /** Menor número = mayor prioridad. -1: el documento no aporta inmueble. */
  static int prioridad(String tipoDocumento) {
    if (tipoDocumento == null) {
      return -1;
    }
    return switch (tipoDocumento) {
      case "HISTORIA_DOMINIO" -> 0;
      case "ESCRITURA_ANTECEDENTE", "ESCRITURA_NOTARIAL" -> 1;
      case "AVALUO" -> 2;
      default -> -1;
    };
  }

  static Resultado resolver(List<Fuente> fuentes) {
    List<Fuente> ordenadas = new ArrayList<>();
    for (Fuente f : fuentes) {
      if (f != null && prioridad(f.tipoDocumento()) >= 0) {
        ordenadas.add(f);
      }
    }
    ordenadas.sort((a, b) -> Integer.compare(prioridad(a.tipoDocumento()), prioridad(b.tipoDocumento())));

    Map<String, Valor> campos = new LinkedHashMap<>();
    List<String> observaciones = new ArrayList<>();
    for (String campo : CAMPOS) {
      Valor ganador = null;
      for (Fuente f : ordenadas) {
        String v = normalizar(f.datos() == null ? null : f.datos().get(campo));
        if (v.isEmpty()) {
          continue;
        }
        if (ganador == null) {
          ganador = new Valor(v, f.documentoId());
        } else if (!comparable(ganador.valor()).equals(comparable(v))) {
          observaciones.add(
              "Discrepancia en "
                  + campo
                  + ": se usa «"
                  + ganador.valor()
                  + "» (documento "
                  + ganador.fuenteDocumentoId()
                  + "); otro documento dice «"
                  + v
                  + "» (documento "
                  + f.documentoId()
                  + ").");
        }
      }
      if (ganador != null) {
        campos.put(campo, ganador);
      }
    }
    return new Resultado(campos, observaciones);
  }

  static String normalizar(String raw) {
    return raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
  }

  /** Comparación sin mayúsculas ni espacios extra; la salida conserva el texto original. */
  static String comparable(String valor) {
    return normalizar(valor).toLowerCase(Locale.ROOT);
  }
}
