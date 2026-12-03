package com.lexia.api.modules.expedientes.escrituracion.masivo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ProgresoDeTest {

  @Test
  void ocrHastaLaMitadYIaHastaElFinal() {
    assertEquals(0, IngestaMasivaEscrituracionService.progresoDe("PENDIENTE", "PENDIENTE"));
    assertEquals(25, IngestaMasivaEscrituracionService.progresoDe("PROCESANDO", "PENDIENTE"));
    assertEquals(50, IngestaMasivaEscrituracionService.progresoDe("COMPLETADO", "PENDIENTE"));
    assertEquals(75, IngestaMasivaEscrituracionService.progresoDe("COMPLETADO", "EN_PROCESO"));
    assertEquals(100, IngestaMasivaEscrituracionService.progresoDe("COMPLETADO", "COMPLETADO"));
  }

  @Test
  void errorDeIaNoBajaElAvanceDelOcr() {
    assertEquals(50, IngestaMasivaEscrituracionService.progresoDe("COMPLETADO", "ERROR"));
  }
}
