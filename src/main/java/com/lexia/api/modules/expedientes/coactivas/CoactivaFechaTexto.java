package com.lexia.api.modules.expedientes.coactivas;

import java.text.Normalizer;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Convierte fechas que la IA devuelve "tal como constan en el documento" a {@link LocalDate}:
 * {@code 4 de enero de 2023}, {@code 04/01/2023}, {@code 4-1-23}, {@code 2023-01-04}. Lo que no se
 * puede interpretar devuelve vacío; quien llama decide si deja el texto literal.
 */
public final class CoactivaFechaTexto {

  /** Relleno que la IA usa cuando ve el dato pero no lo pudo extraer; se trata como vacío. */
  public static final String SIN_EXTRAER = "[DATO EN TEXTO NO EXTRAÍDO POR IA]";

  private static final Map<String, Integer> MESES =
      Map.ofEntries(
          Map.entry("enero", 1),
          Map.entry("febrero", 2),
          Map.entry("marzo", 3),
          Map.entry("abril", 4),
          Map.entry("mayo", 5),
          Map.entry("junio", 6),
          Map.entry("julio", 7),
          Map.entry("agosto", 8),
          Map.entry("septiembre", 9),
          Map.entry("setiembre", 9),
          Map.entry("octubre", 10),
          Map.entry("noviembre", 11),
          Map.entry("diciembre", 12));

  /** «4 de enero de 2023», «04 de Enero del 2023», «4 enero 2023». */
  private static final Pattern LITERAL =
      Pattern.compile("(\\d{1,2})\\s+(?:de\\s+)?([a-z]+)\\s+(?:de\\s+|del\\s+)?(\\d{4})");
  /** 2023-01-04, opcionalmente con hora. */
  private static final Pattern ISO = Pattern.compile("(\\d{4})-(\\d{1,2})-(\\d{1,2})");
  /** 04/01/2023, 4-1-23, 04.01.2023 (día primero, como en Ecuador). */
  private static final Pattern DIA_MES_ANIO =
      Pattern.compile("(?<!\\d)(\\d{1,2})[/.\\-](\\d{1,2})[/.\\-](\\d{4}|\\d{2})(?!\\d)");

  private CoactivaFechaTexto() {}

  /** Null, en blanco o el relleno de la IA. */
  public static boolean vacio(Object valor) {
    if (valor == null) {
      return true;
    }
    String s = valor.toString().trim();
    return s.isEmpty() || s.equalsIgnoreCase("null") || s.equalsIgnoreCase(SIN_EXTRAER);
  }

  public static Optional<LocalDate> interpretar(Object valor) {
    if (vacio(valor)) {
      return Optional.empty();
    }
    if (valor instanceof LocalDate d) {
      return Optional.of(d);
    }
    String s = sinTildes(valor.toString().trim().toLowerCase(Locale.ROOT));
    Matcher m = ISO.matcher(s);
    if (m.find() && m.start() == 0) {
      return fecha(m.group(1), m.group(2), m.group(3));
    }
    m = LITERAL.matcher(s);
    if (m.find()) {
      Integer mes = MESES.get(m.group(2));
      return mes == null ? Optional.empty() : fecha(m.group(3), mes.toString(), m.group(1));
    }
    m = DIA_MES_ANIO.matcher(s);
    if (m.find()) {
      String anio = m.group(3).length() == 2 ? "20" + m.group(3) : m.group(3);
      return fecha(anio, m.group(2), m.group(1));
    }
    return Optional.empty();
  }

  private static Optional<LocalDate> fecha(String anio, String mes, String dia) {
    try {
      return Optional.of(LocalDate.of(Integer.parseInt(anio), Integer.parseInt(mes), Integer.parseInt(dia)));
    } catch (DateTimeException | NumberFormatException e) {
      return Optional.empty();
    }
  }

  private static String sinTildes(String s) {
    return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
  }
}
