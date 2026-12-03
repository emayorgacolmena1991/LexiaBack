package com.lexia.api.modules.expedientes.escrituracion.masivo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaEscrituracionService.Fila;
import org.junit.jupiter.api.Test;

/** Si el encolado de la IA falla al cerrar el OCR, el OCR sigue completado y el item avisa. */
class IaNoEncoladaTest {

  @Test
  void avisaEnElItemSinMarcarElOcrComoFallido() {
    Fila fila = new Fila();
    assertEquals("PENDIENTE", IngestaMasivaEscrituracionService.estadoOcrDe(fila));

    IngestaMasivaEscrituracionService.marcarIaNoEncolada(fila);

    assertEquals(
        "IA no encolada: reintentar", IngestaMasivaEscrituracionService.mensajeIaDe(fila));
    assertEquals("PENDIENTE", IngestaMasivaEscrituracionService.estadoOcrDe(fila));
  }

  @Test
  void sinAvisoPrevioElMensajeEstaVacio() {
    assertNull(IngestaMasivaEscrituracionService.mensajeIaDe(new Fila()));
  }
}
