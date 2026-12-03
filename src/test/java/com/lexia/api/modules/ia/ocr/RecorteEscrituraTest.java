package com.lexia.api.modules.ia.ocr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class RecorteEscrituraTest {

  /** Texto largo: cabecera, relleno sin datos y una sección de linderos al centro. */
  private static String escrituraLarga() {
    return IntStream.range(0, 2000)
        .mapToObj(
            i ->
                i == 1000
                    ? "LINDEROS: NORTE: Solar 19 con 15,00 m; SUR: Solar 21 con 15,00 m"
                    : "relleno de texto del trámite número " + i + " sin datos del inmueble")
        .collect(Collectors.joining("\n"));
  }

  @Test
  void conservaLaSeccionDeLinderosYOmiteElRelleno() {
    String original = escrituraLarga();

    String recorte = RecorteEscritura.recortar(original);

    assertTrue(recorte.length() < original.length() / 2);
    assertTrue(recorte.contains("LINDEROS: NORTE: Solar 19"));
    assertTrue(recorte.contains(RecorteEscritura.MARCA));
    assertTrue(recorte.contains("relleno de texto del trámite número 0 "));
  }

  @Test
  void textoCortoSeDevuelveIgual() {
    String corto = "COMPARECIENTES: Juan\nLINDEROS: norte";

    assertSame(corto, RecorteEscritura.recortar(corto));
  }

  @Test
  void sinSeccionesSeDevuelveIgual() {
    String sinDatos =
        IntStream.range(0, 2000)
            .mapToObj(i -> "relleno de texto del trámite número " + i + " sin datos")
            .collect(Collectors.joining("\n"));

    assertSame(sinDatos, RecorteEscritura.recortar(sinDatos));
  }

  @Test
  void soloAplicaAEscrituraAntecedente() {
    String larga = escrituraLarga();

    assertSame(larga, RecorteEscritura.aplicarA("AVALUO (Certificado)", larga));
    assertSame(larga, RecorteEscritura.aplicarA("ESCRITURA_NOTARIAL", larga));
    assertFalse(RecorteEscritura.aplicarA("ESCRITURA_ANTECEDENTE", larga).equals(larga));
    assertEquals(
        RecorteEscritura.recortar(larga),
        RecorteEscritura.aplicarA("ESCRITURA_ANTECEDENTE (Escritura de compraventa)", larga));
  }
}
