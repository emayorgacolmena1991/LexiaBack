package com.lexia.api.modules.ia.ocr;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Recorte de la escritura antecedente (paso 11). El OCR no trae marcas de página, así que el
 * recorte es por secciones: se conservan las líneas con comparecientes, antecedentes, linderos,
 * superficie y razón de inscripción, con un margen de líneas alrededor, y la cabecera. Un texto
 * corto o sin esas secciones se devuelve completo.
 */
public final class RecorteEscritura {

  /** Por debajo de este tamaño no compensa recortar. */
  static final int UMBRAL_CARACTERES = 30_000;
  static final int MARGEN_LINEAS = 12;
  static final int CABECERA_LINEAS = 80;
  static final String MARCA = "[… recorte: líneas sin datos del inmueble omitidas …]";

  private static final Pattern SECCIONES =
      Pattern.compile(
          "comparec|antecedent|lindero|superficie|cabida|inscripci|cuantia|ubicacion|"
              + "medidas|colindante|hipotec|gravamen|prohibici",
          Pattern.CASE_INSENSITIVE);

  private RecorteEscritura() {}

  /** Aplica el recorte solo a la escritura antecedente; el resto de tipos pasa tal cual. */
  public static String aplicarA(String tipoDocumento, String texto) {
    if (tipoDocumento == null || !tipoDocumento.trim().toUpperCase(Locale.ROOT).startsWith("ESCRITURA_ANTECEDENTE")) {
      return texto;
    }
    return recortar(texto);
  }

  public static String recortar(String texto) {
    if (texto == null || texto.length() < UMBRAL_CARACTERES) {
      return texto;
    }
    String[] lineas = texto.split("\n", -1);
    boolean[] conservar = new boolean[lineas.length];
    boolean hayPalabraClave = false;
    for (int i = 0; i < lineas.length; i++) {
      if (i < CABECERA_LINEAS) {
        conservar[i] = true;
      }
      if (SECCIONES.matcher(sinTildes(lineas[i])).find()) {
        hayPalabraClave = true;
        int desde = Math.max(0, i - MARGEN_LINEAS);
        int hasta = Math.min(lineas.length - 1, i + MARGEN_LINEAS);
        for (int j = desde; j <= hasta; j++) {
          conservar[j] = true;
        }
      }
    }
    int conservadas = 0;
    for (boolean c : conservar) {
      if (c) {
        conservadas++;
      }
    }
    // Sin secciones o recorte casi nulo: no se toca el texto.
    if (!hayPalabraClave || conservadas >= lineas.length * 0.85) {
      return texto;
    }
    List<String> salida = new ArrayList<>();
    boolean omitido = false;
    for (int i = 0; i < lineas.length; i++) {
      if (conservar[i]) {
        if (omitido) {
          salida.add(MARCA);
          omitido = false;
        }
        salida.add(lineas[i]);
      } else {
        omitido = true;
      }
    }
    return String.join("\n", salida);
  }

  private static String sinTildes(String s) {
    return Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
  }
}
