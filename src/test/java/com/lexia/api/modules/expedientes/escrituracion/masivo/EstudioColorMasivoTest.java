package com.lexia.api.modules.expedientes.escrituracion.masivo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Fase 4: color del estudio IA en el lote, independiente del semáforo OCR. */
class EstudioColorMasivoTest {

  @Test
  void dictamenMapeaAColorDelEstudio() {
    assertEquals("VERDE", IngestaMasivaEscrituracionService.estudioDe("COMPLETADO", "APPROVED"));
    assertEquals("NARANJA", IngestaMasivaEscrituracionService.estudioDe("COMPLETADO", "WITH_OBSERVATIONS"));
    assertEquals("ROJO", IngestaMasivaEscrituracionService.estudioDe("COMPLETADO", "REJECTED"));
  }

  @Test
  void sinAnalisisOResumenDesconocidoEsGris() {
    assertEquals("GRIS", IngestaMasivaEscrituracionService.estudioDe("PENDIENTE", null));
    assertEquals("GRIS", IngestaMasivaEscrituracionService.estudioDe("EN_PROCESO", "APPROVED"));
    assertEquals("GRIS", IngestaMasivaEscrituracionService.estudioDe("COMPLETADO", "OK"));
    assertEquals("GRIS", IngestaMasivaEscrituracionService.estudioDe("COMPLETADO", null));
  }
}
