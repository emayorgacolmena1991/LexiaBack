package com.lexia.api.modules.expedientes.coactivas.oficios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CoactivaOficioDetectadoMapeoTest {

  @Test
  void reconoceSoloTiposDeOficio() {
    assertTrue(CoactivaOficioDetectadoService.esOficio("OFICIO"));
    assertTrue(CoactivaOficioDetectadoService.esOficio("oficio_retencion_sb_seps"));
    assertFalse(CoactivaOficioDetectadoService.esOficio("PROVIDENCIA"));
    assertFalse(CoactivaOficioDetectadoService.esOficio(null));
  }

  @Test
  void mapeaTipoDelAnalisisAPestana() {
    assertEquals("SB", CoactivaOficioDetectadoService.tipoOficio("OFICIO_RETENCION_SB_SEPS"));
    assertEquals("SEPS", CoactivaOficioDetectadoService.tipoOficio("OFICIO_SEPS"));
    assertEquals("ANT", CoactivaOficioDetectadoService.tipoOficio("OFICIO_TRANSITO_ANT"));
    assertEquals("EBI", CoactivaOficioDetectadoService.tipoOficio("OFICIO_REGISTRO_PROPIEDAD"));
    assertNull(CoactivaOficioDetectadoService.tipoOficio("OFICIO"));
    assertEquals("SB", CoactivaOficioDetectadoService.tipoOficio("OFICIO_SB_SB"));
  }

  @Test
  void nombreComoLoMuestraLaPantalla() {
    assertEquals("Oficio retencion sb seps", CoactivaOficioDetectadoService.nombreDocumento("OFICIO_RETENCION_SB_SEPS"));
    assertEquals("Oficio", CoactivaOficioDetectadoService.nombreDocumento("OFICIO"));
  }
}
