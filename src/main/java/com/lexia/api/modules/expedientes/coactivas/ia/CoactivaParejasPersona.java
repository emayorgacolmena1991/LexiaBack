package com.lexia.api.modules.expedientes.coactivas.ia;

import com.fasterxml.jackson.databind.JsonNode;
import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Nombre y cédula de un mismo puesto (deudor 1, garante 2, ...) deben venir de la misma persona.
 * Al unir dos lecturas, una cédula nunca se queda pegada al nombre de otra persona.
 */
final class CoactivaParejasPersona {

  static final List<String> PUESTOS =
      List.of(
          "deudor_principal_1",
          "deudor_principal_2",
          "garante_solidario_1",
          "garante_solidario_2",
          "codeudor_1",
          "codeudor_2",
          "coactivado",
          "embargado",
          "depositario",
          "receptor");

  private CoactivaParejasPersona() {}

  /**
   * Deja {@code actual} y {@code nuevo} listos para unirse clave por clave.
   *
   * @param ganaNuevo true si el nombre nuevo reemplaza al actual (fusión con el análisis previo);
   *     false si gana el primero hallado (unión de bloques del mismo análisis)
   */
  static void alinear(
      Function<String, Object> actual,
      Consumer<String> quitarActual,
      Function<String, Object> nuevo,
      Consumer<String> quitarNuevo,
      boolean ganaNuevo) {
    for (String puesto : PUESTOS) {
      String kn = "nombre_" + puesto;
      String kc = "cedula_" + puesto;
      String nombreActual = normalizar(actual.apply(kn));
      String nombreNuevo = normalizar(nuevo.apply(kn));
      if (nombreNuevo.isEmpty()) {
        if (!nombreActual.isEmpty()) {
          // Cédula suelta: no se sabe de quién es; no se pega al nombre ya hallado.
          quitarNuevo.accept(kc);
        }
      } else if (nombreActual.isEmpty()) {
        // La pareja llega entera con el nombre nuevo; una cédula suelta anterior no se conserva.
        quitarActual.accept(kc);
      } else if (!nombreActual.equals(nombreNuevo)) {
        if (ganaNuevo) {
          quitarActual.accept(kc);
        } else {
          quitarNuevo.accept(kn);
          quitarNuevo.accept(kc);
        }
      }
    }
  }

  static String normalizar(Object valor) {
    String s;
    if (valor instanceof JsonNode n) {
      s = n.isNull() || n.isMissingNode() ? "" : n.asText("");
    } else {
      s = valor == null ? "" : valor.toString();
    }
    if ("[DATO EN TEXTO NO EXTRAÍDO POR IA]".equals(s.trim())) {
      return "";
    }
    String sinTildes = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    return sinTildes.replaceAll("\\s+", " ").trim().toUpperCase(Locale.ROOT);
  }
}
