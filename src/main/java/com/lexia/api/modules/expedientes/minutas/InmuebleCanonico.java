package com.lexia.api.modules.expedientes.minutas;

import java.math.BigDecimal;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Valores canónicos del inmueble con su documento fuente. Orden: primero el consolidado del LLM
 * ({@code datosConsolidados.inmueble}, ya resuelto por prioridad en REGLAS_SALIDA); los documentos
 * solo completan lo que falta (historia de dominio → escritura antecedente → avalúo) y cada valor
 * distinto de un documento queda como {@link Discrepancia}. Solo lee; no escribe en la base.
 */
public final class InmuebleCanonico {

  /**
   * Campo canónico. {@code clave}: nombre del catálogo de variables. {@code llm}: nombre en el JSON
   * de {@code datosConsolidados.inmueble}. {@code aliases}: nombres normalizados (sin tildes, sin
   * signos, minúsculas) que pueden llegar en {@code datosClave} de un documento.
   */
  public record Campo(String clave, String llm, List<String> aliases) {}

  public static final List<Campo> CAMPOS =
      List.of(
          new Campo("canton_inmueble", "canton", List.of("cantoninmueble", "canton")),
          new Campo("parroquia_inmueble", "parroquia", List.of("parroquiainmueble", "parroquia")),
          new Campo("provincia_inmueble", "provincia", List.of("provinciainmueble", "provincia")),
          new Campo("lindero_norte", "linderoNorte", List.of("linderonorte", "norte")),
          new Campo("lindero_sur", "linderoSur", List.of("linderosur", "sur")),
          new Campo("lindero_este", "linderoEste", List.of("linderoeste", "este")),
          new Campo("lindero_oeste", "linderoOeste", List.of("linderooeste", "oeste")),
          new Campo(
              "superficie_m2",
              "superficieM2",
              List.of("superficiem2", "superficie", "areasolar", "areatotal")),
          new Campo(
              "descripcion_inmuebles_antecedentes",
              "descripcionAntecedentes",
              List.of(
                  "descripcioninmuebleantecedentes",
                  "descripcioninmueblesantecedentes",
                  "descripcionantecedentes")),
          new Campo(
              "descripcion_inmueble_hipoteca",
              "descripcionHipoteca",
              List.of(
                  "descripcioninmueblehipoteca",
                  "descripcioninmuebleshipoteca",
                  "descripcionhipoteca")),
          new Campo("descripcion_inmueble", "descripcion", List.of("descripcioninmueble")));

  /** Linderos que vienen en un solo texto («NORTE: … SUR: … ESTE: … OESTE: …»). */
  private static final Pattern LINDEROS_COMPUESTOS =
      Pattern.compile(
          "(?i)\\b(NORTE|SUR|ESTE|OESTE)\\s*:\\s*(.*?)(?=[;.]?\\s*\\b(?:NORTE|SUR|ESTE|OESTE)\\s*:|$)",
          Pattern.DOTALL);

  private static final Pattern NUMERO = Pattern.compile("\\d+(?:[.,]\\d+)?");

  private InmuebleCanonico() {}

  /** Documento con sus claves extraídas. Solo los de tipo de inmueble participan. */
  public record Fuente(String tipoDocumento, String documentoId, Map<String, String> datos) {}

  public record Valor(String valor, String fuenteDocumentoId) {}

  /** Dos fuentes dan valores distintos: el documento {@code documentoId} debe revisarse. */
  public record Discrepancia(String campo, String documentoId, String mensaje) {}

  public record Resultado(Map<String, Valor> campos, List<Discrepancia> discrepancias) {}

  /** Menor número = mayor prioridad. -1: el documento no aporta inmueble. */
  public static int prioridad(String tipoDocumento) {
    if (tipoDocumento == null) {
      return -1;
    }
    // Los tipos llegan con sufijo, p. ej. «AVALUO (Certificado de Avalúo…)».
    String t = tipoDocumento.trim().toUpperCase(Locale.ROOT);
    if (t.startsWith("HISTORIA_DOMINIO")) {
      return 0;
    }
    if (t.startsWith("ESCRITURA_ANTECEDENTE") || t.startsWith("ESCRITURA_NOTARIAL")) {
      return 1;
    }
    if (t.startsWith("AVALUO")) {
      return 2;
    }
    return -1;
  }

  public static Resultado resolver(List<Fuente> fuentes) {
    return resolver(Map.of(), fuentes);
  }

  /**
   * @param consolidado valores del LLM por {@link Campo#clave()}; gana sobre cualquier documento.
   */
  public static Resultado resolver(Map<String, Valor> consolidado, List<Fuente> fuentes) {
    List<Fuente> ordenadas = new ArrayList<>();
    for (Fuente f : fuentes) {
      if (f != null && prioridad(f.tipoDocumento()) >= 0) {
        ordenadas.add(f);
      }
    }
    ordenadas.sort((a, b) -> Integer.compare(prioridad(a.tipoDocumento()), prioridad(b.tipoDocumento())));

    Map<String, Valor> campos = new LinkedHashMap<>();
    List<Discrepancia> discrepancias = new ArrayList<>();
    for (Campo campo : CAMPOS) {
      Valor ganador = null;
      Valor delLlm = consolidado.get(campo.clave());
      if (delLlm != null && !normalizar(delLlm.valor()).isEmpty()) {
        ganador = new Valor(normalizar(delLlm.valor()), delLlm.fuenteDocumentoId());
      }
      for (Fuente f : ordenadas) {
        String v = valorEnDocumento(f.datos(), campo);
        if (v.isEmpty()) {
          continue;
        }
        if (ganador == null) {
          ganador = new Valor(v, f.documentoId());
        } else if (!iguales(campo, ganador.valor(), v)) {
          discrepancias.add(
              new Discrepancia(
                  campo.clave(),
                  f.documentoId(),
                  "Discrepancia en «"
                      + campo.llm()
                      + "»: se usa «"
                      + ganador.valor()
                      + "» (documento "
                      + ganador.fuenteDocumentoId()
                      + "); el documento "
                      + f.documentoId()
                      + " dice «"
                      + v
                      + "»."));
        }
      }
      if (ganador != null) {
        campos.put(campo.clave(), ganador);
      }
    }
    return new Resultado(campos, discrepancias);
  }

  /** Valor de un documento para un campo: alias directos o, en linderos, el texto compuesto. */
  static String valorEnDocumento(Map<String, String> datos, Campo campo) {
    if (datos == null || datos.isEmpty()) {
      return "";
    }
    Map<String, String> indice = new HashMap<>();
    for (Map.Entry<String, String> e : datos.entrySet()) {
      if (e.getKey() == null) {
        continue;
      }
      String clave = e.getKey().substring(e.getKey().lastIndexOf('.') + 1);
      String norm = claveNormalizada(clave);
      if (!norm.isEmpty() && e.getValue() != null && !e.getValue().isBlank()) {
        indice.putIfAbsent(norm, normalizar(e.getValue()));
      }
    }
    for (String alias : campo.aliases()) {
      String v = indice.get(alias);
      if (v != null) {
        return v;
      }
    }
    if (campo.clave().startsWith("lindero_")) {
      String compuesto = indice.get("linderos");
      if (compuesto == null) {
        compuesto = indice.get("lindero");
      }
      if (compuesto != null) {
        return direccionDeCompuesto(compuesto, campo.clave().substring("lindero_".length()));
      }
    }
    return "";
  }

  /** Extrae «NORTE: …» de un texto de linderos; vacío si no aparece esa dirección. */
  static String direccionDeCompuesto(String texto, String direccion) {
    Matcher m = LINDEROS_COMPUESTOS.matcher(texto);
    while (m.find()) {
      if (m.group(1).equalsIgnoreCase(direccion)) {
        return normalizar(m.group(2));
      }
    }
    return "";
  }

  static String claveNormalizada(String clave) {
    String sinTildes = Normalizer.normalize(clave, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    return sinTildes.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
  }

  static boolean iguales(Campo campo, String a, String b) {
    if (campo.clave().equals("superficie_m2")) {
      BigDecimal na = numero(a);
      BigDecimal nb = numero(b);
      if (na != null && nb != null) {
        return na.compareTo(nb) == 0;
      }
    }
    return comparable(a).equals(comparable(b));
  }

  /** Primer número del texto («79.76 m2», «120,00 m²»), con punto decimal. El «2» de «m2» no cuenta. */
  static BigDecimal numero(String raw) {
    Matcher m = NUMERO.matcher(normalizar(raw));
    if (!m.find()) {
      return null;
    }
    try {
      return new BigDecimal(m.group().replace(',', '.'));
    } catch (NumberFormatException e) {
      return null;
    }
  }

  public static String normalizar(String raw) {
    return raw == null ? "" : raw.trim().replaceAll("\\s+", " ");
  }

  /** Comparación sin mayúsculas ni espacios extra; la salida conserva el texto original. */
  static String comparable(String valor) {
    return normalizar(valor).toLowerCase(Locale.ROOT);
  }
}
