package com.lexia.api.modules.expedientes.escrituracion.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Dictamen;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Observacion;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Fase 3: la evidencia de cada observación debe aparecer en el OCR de su documento. */
class EvidenciaCotejoTest {

  private static final String OCR =
      "<expediente_ocr>\n"
          + "<documento id=\"d1\" tipo=\"CEDULA\" nombre=\"cedula.pdf\">\n"
          + "Apellidos y nombres: ARÉVALO TORRES MARÍA LUCÍA\n"
          + "</documento>\n"
          + "</expediente_ocr>\n";

  private static Observacion con(String documentoId, String evidencia) {
    return new Observacion(
        "R04", "HIGH", "Nombres distintos", documentoId, List.of(), null, "R04", evidencia, 0.9, false);
  }

  private static Observacion unica(Dictamen d) {
    assertEquals(1, d.observaciones().size());
    return d.observaciones().get(0);
  }

  @Test
  void evidenciaLiteralNoSeMarca() {
    Dictamen d =
        EvidenciaCotejo.verificar(
            new Dictamen("WITH_OBSERVATIONS", "r", List.of(con("d1", "ARÉVALO TORRES MARÍA")), List.of()),
            OCR,
            UUID.randomUUID());
    assertFalse(unica(d).revisar());
  }

  @Test
  void evidenciaSinTildesYEspaciosCoincide() {
    Dictamen d =
        EvidenciaCotejo.verificar(
            new Dictamen("WITH_OBSERVATIONS", "r", List.of(con("d1", "arevalo  torres maria")), List.of()),
            OCR,
            UUID.randomUUID());
    assertFalse(unica(d).revisar());
  }

  @Test
  void evidenciaAusenteSeMarcaSinDescartar() {
    Dictamen d =
        EvidenciaCotejo.verificar(
            new Dictamen("WITH_OBSERVATIONS", "r", List.of(con("d1", "PAREDES LOOR")), List.of()),
            OCR,
            UUID.randomUUID());
    assertEquals(1, d.observaciones().size());
    assertTrue(unica(d).revisar());
  }

  @Test
  void sinEvidenciaOSinDocumentoSeMarca() {
    Dictamen d =
        EvidenciaCotejo.verificar(
            new Dictamen(
                "WITH_OBSERVATIONS",
                "r",
                List.of(con("d1", null), con(null, "ARÉVALO TORRES MARÍA LUCÍA"), con("d9", "ARÉVALO TORRES")),
                List.of()),
            OCR,
            UUID.randomUUID());
    assertEquals(3, d.observaciones().size());
    assertTrue(d.observaciones().stream().allMatch(Observacion::revisar));
  }

  @Test
  void dictamenNuloOSinObservacionesQuedaIgual() {
    assertNull(EvidenciaCotejo.verificar(null, OCR, UUID.randomUUID()));
    Dictamen vacio = new Dictamen("APPROVED", "ok", List.of(), List.of());
    assertEquals(vacio, EvidenciaCotejo.verificar(vacio, OCR, UUID.randomUUID()));
  }

  @Test
  void normalizarQuitaTildesMayusculasYSignos() {
    assertEquals("arevalo torres maria", EvidenciaCotejo.normalizar("ARÉVALO, Torres  MARÍA."));
  }
}
