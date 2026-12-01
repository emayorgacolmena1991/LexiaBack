package com.lexia.api.modules.expedientes.cierre;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.ObservacionCotejoItem;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CorreoAfiliadoObservacionesTest {

  private static ObservacionCotejoItem obs(String mensaje, UUID doc, String faltante) {
    return new ObservacionCotejoItem(
        UUID.randomUUID(), "X", "HIGH", mensaje, "OPEN", Instant.now(), doc, List.of(), faltante);
  }

  @Test
  void lineasSinCodigosNiRepetidasYFaltantesConNombre() {
    var lineas =
        CierreExpedienteService.lineas(
            List.of(
                obs("EJD.V3: la cédula está vencida", UUID.randomUUID(), null),
                obs("la cédula está vencida", UUID.randomUUID(), null),
                obs("Debe cargarse el documento", null, "AVALUO")),
            Map.of("AVALUO", "Certificado de avalúo"));
    assertEquals(
        List.of("La cédula está vencida", "Certificado de avalúo: Debe cargarse el documento"), lineas);
  }

  @Test
  void elCorreoAgrupaPorDocumentoYFaltantes() {
    String texto =
        CorreoAfiliado.texto(
            "VIVIENDA TERMINADA",
            List.of(
                new CorreoAfiliado.Grupo("Cédula del vendedor", List.of("Está vencida")),
                new CorreoAfiliado.Grupo("Documentos faltantes", List.of("Certificado de avalúo")),
                new CorreoAfiliado.Grupo("Otras observaciones", List.of())),
            new CorreoAfiliado.Firma("", "", "", ""));
    int documento = texto.indexOf("Cédula del vendedor:\n  • Está vencida");
    int faltantes = texto.indexOf("Documentos faltantes:\n  • Certificado de avalúo");
    assertTrue(documento > 0 && faltantes > documento);
    assertTrue(!texto.contains("Otras observaciones"));
  }
}
