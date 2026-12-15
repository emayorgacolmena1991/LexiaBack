package com.lexia.api.modules.expedientes.escrituracion.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Dictamen;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Observacion;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CotejoPostProcesoTest {

  private static final UUID TENANT = UUID.randomUUID();

  private static Observacion obs(String severidad) {
    return new Observacion("R05", severidad, "mensaje", "d1", List.of(), null, "R05", "ev", null, false);
  }

  @Test
  void sinObservacionesEsApprovedAunqueLaIaDigaWithObservations() {
    // Caso r07-limpio: la IA dijo WITH_OBSERVATIONS sin ninguna observación.
    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT, new Dictamen("WITH_OBSERVATIONS", "r", List.of()), "", List.of());

    assertEquals("APPROVED", r.dictamen().estado());
    assertEquals(0, r.dictamen().observaciones().size());
  }

  @Test
  void soloMediumEsWithObservationsAunqueLaIaDijeraApproved() {
    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT, new Dictamen("APPROVED", "r", List.of(obs("MEDIUM"))), "", List.of());

    assertEquals("WITH_OBSERVATIONS", r.dictamen().estado());
  }

  @Test
  void highConRejectedDeLaIaSeConserva() {
    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT, new Dictamen("REJECTED", "r", List.of(obs("HIGH"))), "", List.of());

    assertEquals("REJECTED", r.dictamen().estado());
  }

  @Test
  void highConWithObservationsDeLaIaQuedaWithObservations() {
    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT, new Dictamen("WITH_OBSERVATIONS", "r", List.of(obs("HIGH"))), "", List.of());

    assertEquals("WITH_OBSERVATIONS", r.dictamen().estado());
  }

  private static Observacion conTipo(String tipo, String severidad) {
    return new Observacion("R05", severidad, "mensaje", "d1", List.of(), null, "R05", "ev", null,
        false, tipo);
  }

  @Test
  void faltanteHighBajaAMediumYNoRechaza() {
    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT,
            new Dictamen("REJECTED", "r", List.of(conTipo("FALTANTE", "HIGH"))),
            "",
            List.of());

    assertEquals("MEDIUM", r.dictamen().observaciones().get(0).severidad());
    assertEquals("WITH_OBSERVATIONS", r.dictamen().estado());
  }

  @Test
  void vigenciaYFormatoSeDescartan() {
    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT,
            new Dictamen(
                "WITH_OBSERVATIONS",
                "r",
                List.of(conTipo("VIGENCIA", "HIGH"), conTipo("FORMATO", "MEDIUM"))),
            "",
            List.of());

    assertEquals(0, r.dictamen().observaciones().size());
    assertEquals("APPROVED", r.dictamen().estado());
  }

  @Test
  void rejectedSinFondoHighQuedaWithObservations() {
    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT,
            new Dictamen("REJECTED", "r", List.of(conTipo("FONDO", "MEDIUM"))),
            "",
            List.of());

    assertEquals("WITH_OBSERVATIONS", r.dictamen().estado());
  }

  private static com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable
      requisito(String tipo, String descripcion) {
    return new com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable(
        tipo, descripcion, true, false, false, null, null, "ALL", 0, 0);
  }

  @Test
  void faltanteDeRequisitoSinIaQuedaWithObservationsComoJava() {
    // faltante-no-rechaza: solo faltan documentos; sin llamada a la IA.
    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT,
            new Dictamen("APPROVED", "r", List.of()),
            "",
            List.of(),
            List.of(requisito("CERT_PREDIAL", "Predial del año en curso")));

    assertEquals("WITH_OBSERVATIONS", r.dictamen().estado());
    assertEquals(1, r.javaObservaciones().size());
    Observacion f = r.javaObservaciones().get(0);
    assertEquals("MEDIUM", f.severidad());
    assertEquals("CERT_PREDIAL", f.tipoDocumentoFaltante());
    assertEquals(Observacion.TIPO_FALTANTE, f.tipo());
  }

  @Test
  void faltanteNoSeDuplicaSiLaIaYaReportaElMismoTipo() {
    Observacion iaFaltante =
        new Observacion("FALTANTE", "MEDIUM", "Falta predial", null, List.of(), "CERT_PREDIAL",
            "OTRA", null, null, false, Observacion.TIPO_FALTANTE);

    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT,
            new Dictamen("WITH_OBSERVATIONS", "r", List.of(iaFaltante)),
            "",
            List.of(),
            List.of(requisito("CERT_PREDIAL", "Predial")));

    // La faltante de la IA se descarta; queda una sola, la de Java (origen JAVA).
    assertEquals(1, r.dictamen().observaciones().size());
    assertEquals(1, r.javaObservaciones().size());
    assertEquals("FALTANTE_CERT_PREDIAL", r.dictamen().observaciones().get(0).codigo());
  }

  @Test
  void observacionJavaCuentaParaElEstadoYSeReportaComoOrigenJava() {
    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT, new Dictamen("APPROVED", "r", List.of()), "", List.of(obs("HIGH")));

    assertEquals("WITH_OBSERVATIONS", r.dictamen().estado());
    assertEquals(1, r.javaObservaciones().size());
  }
}
