package com.lexia.api.modules.expedientes.escrituracion.masivo;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.lexia.api.common.api.ApiException;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReglasLoteMasivoTest {

  @Test
  void eliminarLoteSinProcesosNiPromovidosPasa() {
    assertDoesNotThrow(() -> IngestaMasivaEscrituracionService.exigirEliminable("BORRADOR", 0, 0, 0));
  }

  @Test
  void noEliminaUnLoteConfirmado() {
    ApiException ex =
        assertThrows(
            ApiException.class,
            () -> IngestaMasivaEscrituracionService.exigirEliminable("CONFIRMADO", 0, 0, 0));
    assertEquals("LOTE_CONFIRMADO", ex.getCode());
  }

  @Test
  void noEliminaUnLoteConProcesosEnCursoOEnCola() {
    ApiException enCurso =
        assertThrows(
            ApiException.class,
            () -> IngestaMasivaEscrituracionService.exigirEliminable("BORRADOR", 2, 0, 0));
    ApiException encolado =
        assertThrows(
            ApiException.class,
            () -> IngestaMasivaEscrituracionService.exigirEliminable("BORRADOR", 0, 1, 0));
    assertEquals("LOTE_EN_PROCESO", enCurso.getCode());
    assertEquals("LOTE_EN_PROCESO", encolado.getCode());
  }

  @Test
  void noEliminaUnLoteConExpedientesPromovidos() {
    ApiException ex =
        assertThrows(
            ApiException.class,
            () -> IngestaMasivaEscrituracionService.exigirEliminable("BORRADOR", 0, 0, 3));
    assertEquals("LOTE_CON_EXPEDIENTES_PROMOVIDOS", ex.getCode());
  }

  @Test
  void validarSoloAceptaRojoOAmbar() {
    assertDoesNotThrow(
        () -> IngestaMasivaEscrituracionService.exigirValidable(List.of("ROJO")));
    assertDoesNotThrow(
        () -> IngestaMasivaEscrituracionService.exigirValidable(List.of("NARANJA")));
    ApiException verde =
        assertThrows(
            ApiException.class,
            () -> IngestaMasivaEscrituracionService.exigirValidable(List.of("VERDE")));
    assertEquals("EXPEDIENTE_NO_VALIDABLE", verde.getCode());
  }

  @Test
  void sinExpedienteNoHayNadaQueValidar() {
    assertDoesNotThrow(() -> IngestaMasivaEscrituracionService.exigirValidable(List.of()));
  }
}
