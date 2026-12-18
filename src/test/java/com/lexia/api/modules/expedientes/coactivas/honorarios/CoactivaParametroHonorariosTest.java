package com.lexia.api.modules.expedientes.coactivas.honorarios;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CoactivaParametroHonorariosTest {

  private static final LocalDate DESDE = LocalDate.of(2026, 12, 1);

  @Test
  void vigenteDesdeSuFechaInicialEnAdelante() {
    CoactivaParametroHonorarios p = nueva();

    assertFalse(p.vigenteEn(DESDE.minusDays(1)));
    assertTrue(p.vigenteEn(DESDE));
    assertTrue(p.vigenteEn(DESDE.plusYears(5)));
  }

  @Test
  void alCerrarNoAplicaDespuesDeLaFechaDeCierre() {
    CoactivaParametroHonorarios p = nueva();
    p.cerrarEl(LocalDate.of(2026, 12, 17), UUID.randomUUID());

    assertTrue(p.vigenteEn(LocalDate.of(2026, 12, 17)));
    assertFalse(p.vigenteEn(LocalDate.of(2026, 12, 18)));
  }

  @Test
  void noSePuedeCerrarAntesDeEmpezar() {
    CoactivaParametroHonorarios p = nueva();

    assertThrows(
        IllegalArgumentException.class,
        () -> p.cerrarEl(DESDE.minusDays(1), UUID.randomUUID()));
  }

  private static CoactivaParametroHonorarios nueva() {
    return CoactivaParametroHonorarios.abrir(
        UUID.randomUUID(),
        new BigDecimal("15.00"),
        new BigDecimal("15.00"),
        DESDE,
        UUID.randomUUID());
  }
}
