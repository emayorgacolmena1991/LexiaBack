package com.lexia.api.modules.expedientes.coactivas.oficios;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Número de oficio {@code NNNN-AAAA-<SIGLAS>-<TIPO>-<ENTIDAD>}, p. ej. {@code 0001-2026-MXBM-SB-BANECUADOR B.P.}.
 * La matriz de las abogadas lo escribe con espacios sueltos ({@code 0002- 2026-MXBM-...}); se normaliza
 * quitando los espacios alrededor de los guiones.
 */
public record CoactivaOficioNumero(int secuencial, int anio, String siglas, String tipo, String entidad) {

  private static final Pattern NUMERO =
      Pattern.compile("^(\\d{1,5})-(\\d{4})-([A-Z0-9]{2,10})-([A-Z]{2,8})-(.+)$");

  /** Mayúsculas, sin espacios junto a los guiones ni dobles, sin espacios al final. */
  public static String normalizar(String literal) {
    if (literal == null) {
      return "";
    }
    return literal
        .replace(' ', ' ')
        .trim()
        .toUpperCase(Locale.ROOT)
        .replaceAll("\\s*-\\s*", "-")
        .replaceAll("\\s+", " ");
  }

  public static Optional<CoactivaOficioNumero> leer(String literal) {
    Matcher m = NUMERO.matcher(normalizar(literal));
    if (!m.matches()) {
      return Optional.empty();
    }
    int secuencial = Integer.parseInt(m.group(1));
    if (secuencial == 0) {
      return Optional.empty();
    }
    return Optional.of(
        new CoactivaOficioNumero(secuencial, Integer.parseInt(m.group(2)), m.group(3), m.group(4), m.group(5).trim()));
  }

  /** {@code 0007-2026-MXBM-SEPS-BANECUADOR B.P.} */
  public static String formatear(int secuencial, int anio, String siglas, String tipo, String entidad) {
    return "%04d-%d-%s-%s-%s".formatted(secuencial, anio, siglas, tipo, entidad);
  }

  public String texto() {
    return formatear(secuencial, anio, siglas, tipo, entidad);
  }
}
