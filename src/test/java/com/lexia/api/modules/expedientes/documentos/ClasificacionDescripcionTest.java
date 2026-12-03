package com.lexia.api.modules.expedientes.documentos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class ClasificacionDescripcionTest {

  @Test
  void recortaEspaciosYLimitaAlTamanoDeLaColumna() {
    assertEquals(
        "Escritura de x", ClasificacionDocumentoService.recortarDescripcion("  Escritura   de x "));
    assertEquals(
        LegalDocument.MAX_DESCRIPCION_OTRO,
        ClasificacionDocumentoService.recortarDescripcion("a".repeat(200)).length());
  }

  @Test
  void vacioONuloNoGuardaNada() {
    assertNull(ClasificacionDocumentoService.recortarDescripcion(null));
    assertNull(ClasificacionDocumentoService.recortarDescripcion("   "));
  }
}
