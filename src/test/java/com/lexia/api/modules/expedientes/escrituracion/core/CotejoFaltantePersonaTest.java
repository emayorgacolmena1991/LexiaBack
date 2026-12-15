package com.lexia.api.modules.expedientes.escrituracion.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Dictamen;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Observacion;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CotejoFaltantePersonaTest {

  private static final UUID TENANT = UUID.randomUUID();

  @Test
  void observacionIaPorTipoNoSuprimeFaltantePorPersona() {
    Observacion iaCedula =
        new Observacion("OBS-1", "MEDIUM", "Falta cédula", "d1", List.of(), "CEDULA", "R04", "ev", null, false,
            Observacion.TIPO_FALTANTE);
    RequisitoAplicable p2 = persona("CEDULA", "p2");

    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT,
            new Dictamen("WITH_OBSERVATIONS", "r", List.of(iaCedula)),
            "",
            List.of(),
            List.of(p2),
            Map.of("CEDULA|p2", "Falta CEDULA de la persona (número buscado 0987654321)."));

    assertEquals(1, r.javaObservaciones().size());
    Observacion faltante = r.javaObservaciones().get(0);
    assertEquals("FALTANTE_CEDULA", faltante.codigo());
    assertTrue(faltante.requiereRevision());
    assertTrue(faltante.evidencia().contains("0987654321"));
  }

  @Test
  void faltanteIaQueJavaYaReportaSeDescartaYQuedaLaDeJava() {
    Observacion iaCedula =
        new Observacion("OBS-1", "MEDIUM", "Falta cédula", "d1", List.of(), "CEDULA", "R04", "ev", null, false,
            Observacion.TIPO_FALTANTE);
    RequisitoAplicable general =
        new RequisitoAplicable("CEDULA", "Cédula", true, false, false, null, null, "Guayaquil", 0, 1, null);

    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT, new Dictamen("WITH_OBSERVATIONS", "r", List.of(iaCedula)), "", List.of(), List.of(general),
            Map.of());

    assertEquals(1, r.javaObservaciones().size());
    assertEquals(1, r.dictamen().observaciones().size());
    assertEquals("FALTANTE_CEDULA", r.dictamen().observaciones().get(0).codigo());
  }

  @Test
  void faltanteIaConElNumeroDeLaPersonaSeDescarta() {
    Observacion iaPersona =
        new Observacion("OBS-2", "MEDIUM", "Falta cédula del 0987654321", "d1", List.of(), "CEDULA", "OTRA",
            null, null, false, Observacion.TIPO_FALTANTE);

    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT, new Dictamen("WITH_OBSERVATIONS", "r", List.of(iaPersona)), "", List.of(),
            List.of(persona("CEDULA", "p2")),
            Map.of("CEDULA|p2", "Falta CEDULA (número buscado 0987654321)."));

    assertEquals(1, r.dictamen().observaciones().size());
    assertEquals("FALTANTE_CEDULA", r.dictamen().observaciones().get(0).codigo());
  }

  @Test
  void faltantesDePersonasDistintasDelMismoTipoSeConservanTodos() {
    CotejoPostProceso.Resultado r =
        CotejoPostProceso.aplicar(
            TENANT,
            new Dictamen("WITH_OBSERVATIONS", "r", List.of()),
            "",
            List.of(),
            List.of(persona("CEDULA", "p1"), persona("CEDULA", "p2")),
            Map.of(
                "CEDULA|p1", "Falta CEDULA (número buscado 1712345678).",
                "CEDULA|p2", "Falta CEDULA (número buscado 0987654321)."));

    assertEquals(2, r.javaObservaciones().size());
  }

  private static RequisitoAplicable persona(String tipo, String comparecienteId) {
    return new RequisitoAplicable(tipo, "Cédula", true, false, true, "COMPARECIENTE", null, "Guayaquil", 0, 1,
        comparecienteId);
  }
}
