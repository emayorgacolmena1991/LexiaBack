package com.lexia.api.modules.expedientes.coactivas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class CoactivaFechaTextoTest {

  private static final LocalDate ENERO_4 = LocalDate.of(2023, 1, 4);

  @ParameterizedTest
  @ValueSource(
      strings = {
        "4 de enero de 2023",
        "04 de Enero del 2023",
        "4 DE ENERO DE 2023",
        "Portoviejo, 4 de enero de 2023, a las 10:30",
        "04/01/2023",
        "4/1/2023",
        "04-01-2023",
        "04.01.2023",
        "04/01/23",
        "2023-01-04",
        "2023-01-04T10:15:00",
        "  2023-01-04  "
      })
  void formatosQueLaIaDevuelve(String texto) {
    assertEquals(Optional.of(ENERO_4), CoactivaFechaTexto.interpretar(texto));
  }

  @Test
  void mesesConTildeYSetiembre() {
    assertEquals(Optional.of(LocalDate.of(2024, 9, 30)), CoactivaFechaTexto.interpretar("30 de setiembre de 2024"));
    assertEquals(Optional.of(LocalDate.of(2024, 9, 30)), CoactivaFechaTexto.interpretar("30 de septiembre de 2024"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "   ",
        "null",
        "[DATO EN TEXTO NO EXTRAÍDO POR IA]",
        "sin fecha",
        "31/02/2023",
        "4 de enerito de 2023",
        "2023-13-01",
        "12345"
      })
  void invalidosOVaciosNoSeInterpretan(String texto) {
    assertEquals(Optional.empty(), CoactivaFechaTexto.interpretar(texto));
  }

  @Test
  void vacioReconoceElRellenoDeLaIa() {
    assertTrue(CoactivaFechaTexto.vacio(null));
    assertTrue(CoactivaFechaTexto.vacio("  "));
    assertTrue(CoactivaFechaTexto.vacio("[dato en texto no extraído por ia]"));
    assertFalse(CoactivaFechaTexto.vacio("4 de enero de 2023"));
  }

  @Test
  void aceptaUnaFechaYaConvertida() {
    assertEquals(Optional.of(ENERO_4), CoactivaFechaTexto.interpretar(ENERO_4));
  }
}
