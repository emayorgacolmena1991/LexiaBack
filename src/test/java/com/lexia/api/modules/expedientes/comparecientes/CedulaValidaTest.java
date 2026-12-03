package com.lexia.api.modules.expedientes.comparecientes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CedulaValidaTest {

  @Test
  void aceptaCedulaValidaYRechazaDigitoVerificadorErrado() {
    assertTrue(ComparecientesService.esCedulaValida("0926118472"));
    assertFalse(ComparecientesService.esCedulaValida("0926118473"));
  }

  @Test
  void rechazaProvinciaFueraDeRangoYTercerDigitoAlto() {
    assertFalse(ComparecientesService.esCedulaValida("2526118472"));
    assertFalse(ComparecientesService.esCedulaValida("0996118472"));
  }

  @Test
  void ignoraTelefonoDeDiezDigitosAntesDeLaCedula() {
    String ocr = "Tel. 0991234567, cédula 0926118472";
    assertEquals("0926118472", ComparecientesService.cedulaValida(ocr));
  }

  @Test
  void sinCedulaValidaDevuelveNull() {
    assertNull(ComparecientesService.cedulaValida("Tel. 0991234567 sin cédula"));
    assertNull(ComparecientesService.cedulaValida(null));
  }
}
