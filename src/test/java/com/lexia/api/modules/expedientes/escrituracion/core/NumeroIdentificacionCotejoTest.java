package com.lexia.api.modules.expedientes.escrituracion.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService.Resolucion;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DocumentoExtraido;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class NumeroIdentificacionCotejoTest {

  private static final String CANTON = "Guayaquil";

  @Test
  void numerosDeDevuelveTodosLosNumerosSeparadosPorBarraYLetraY() {
    assertEquals(
        Set.of("1712345678", "0987654321"),
        IaAnalysisService.numerosDe(doc("1712345678 / 0987654321")));
    assertEquals(
        Set.of("1712345678", "0987654321"),
        IaAnalysisService.numerosDe(doc("1712345678 y 0987654321")));
  }

  @Test
  void numerosDeConUnSoloNumeroYTrece() {
    assertEquals(Set.of("1712345678"), IaAnalysisService.numerosDe(doc("1712345678")));
    assertEquals(Set.of("1712345678901"), IaAnalysisService.numerosDe(doc("1712345678901")));
    assertTrue(IaAnalysisService.numerosDe(doc(null)).isEmpty());
  }

  @Test
  void personasPresentesReconoceCadaPersonaDeUnPdfDeDos() {
    Map<String, String> ids = Map.of("p1", "1712345678", "p2", "0987654321");
    List<RequisitoAplicable> requisitos =
        List.of(requisito("CEDULA", "p1"), requisito("CEDULA", "p2"));
    List<DocumentoExtraido> docs =
        List.of(
            new DocumentoExtraido(
                "d1", "CEDULA", null, Map.of("numeroIdentificacion", "1712345678 / 0987654321")));

    Set<String> presentes = IaAnalysisService.personasPresentes(docs, ids, requisitos);

    assertEquals(Set.of("CEDULA|p1", "CEDULA|p2"), presentes);
  }

  @Test
  void evidenciaDelFaltantePorPersonaDiceQueNumeroSeBuscoYQueDocumentosLoTraen() {
    Map<String, String> ids = Map.of("p1", "1712345678", "p2", "0987654321");
    List<RequisitoAplicable> faltan = List.of(requisito("CEDULA", "p1"));
    List<DocumentoExtraido> docs =
        List.of(
            new DocumentoExtraido(
                "d1", "CEDULA", null, Map.of("numeroIdentificacion", "0987654321")));

    Map<String, String> evidencias = IaAnalysisService.evidenciasPersona(faltan, ids, docs);

    String evidencia = evidencias.get("CEDULA|p1");
    assertTrue(evidencia.contains("número buscado 1712345678"));
    assertTrue(evidencia.contains("ninguno"));
    assertFalse(evidencia.contains("0987654321"));
  }

  @Test
  void dosVendedoresYUnaCedulaDeUnoDaUnSoloFaltanteDelOtro() {
    Map<String, String> ids = Map.of("p1", "1712345678", "p2", "0987654321");
    List<DocumentoExtraido> docs =
        List.of(new DocumentoExtraido("d1", "CEDULA", null, Map.of("numeroIdentificacion", "1712345678")));

    List<RequisitoAplicable> faltan =
        IaAnalysisService.faltantes(resolucion(requisito("CEDULA", "p1"), requisito("CEDULA", "p2")), List.of(), docs, ids);

    assertEquals(1, faltan.size());
    assertEquals("p2", faltan.get(0).comparecienteId());
  }

  @Test
  void cedulaConAmbosNumerosNoDaFaltantes() {
    Map<String, String> ids = Map.of("p1", "1712345678", "p2", "0987654321");
    List<DocumentoExtraido> docs =
        List.of(new DocumentoExtraido("d1", "CEDULA", null, Map.of("numeroIdentificacion", "1712345678 / 0987654321")));

    assertTrue(
        IaAnalysisService.faltantes(resolucion(requisito("CEDULA", "p1"), requisito("CEDULA", "p2")), List.of(), docs, ids)
            .isEmpty());
  }

  @Test
  void faltantesDelMismoTipoDePersonasDistintasNoSeDeduplican() {
    Map<String, String> ids = Map.of("p1", "1712345678", "p2", "0987654321");

    List<RequisitoAplicable> faltan =
        IaAnalysisService.faltantes(resolucion(requisito("CEDULA", "p1"), requisito("CEDULA", "p2")), List.of(), List.of(), ids);

    assertEquals(2, faltan.size());
  }

  @Test
  void mismoNumeroEnDosComparecientesEsUnSoloFaltante() {
    Map<String, String> ids = Map.of("p1", "1712345678", "p2", "1712345678");

    List<RequisitoAplicable> faltan =
        IaAnalysisService.faltantes(resolucion(requisito("CEDULA", "p1"), requisito("CEDULA", "p2")), List.of(), List.of(), ids);

    assertEquals(1, faltan.size());
  }

  @Test
  void presenciaPorOcrDistingueCedulaYPapeletaDeCadaPersona() {
    Map<String, String> ids = Map.of("p1", "1712345678", "p2", "0987654321");
    String ocr =
        "<expediente_ocr>\n"
            + "<documento id=\"d1\" tipo=\"CEDULA\">\nREPUBLICA DEL ECUADOR 1712-345678\n</documento>\n"
            + "<documento id=\"d2\">\nCERTIFICADO DE VOTACIÓN 0 9 8 7 6 5 4 3 2 1\n</documento>\n"
            + "<documento id=\"d3\" tipo=\"HISTORIA_DOMINIO\">\nREPUBLICA DEL ECUADOR 1712345678\n</documento>\n"
            + "</expediente_ocr>";

    assertEquals(Set.of("CEDULA|p1", "PAPELETA|p2"), IaAnalysisService.presenciaPorOcr(ocr, ids));
  }

  private static Resolucion resolucion(RequisitoAplicable... requisitos) {
    return new Resolucion("VIV_TERMINADA_IND", CANTON, true, List.of(), List.of(requisitos), List.of());
  }

  private static DocumentoExtraido doc(String numero) {
    return new DocumentoExtraido(
        "d", "CEDULA", null,
        numero == null ? Map.of() : Map.of("numeroIdentificacion", numero));
  }

  private static RequisitoAplicable requisito(String tipo, String comparecienteId) {
    return new RequisitoAplicable(
        tipo, "Cédula", true, false, true, "COMPARECIENTE", null, CANTON, 0, 1, comparecienteId);
  }
}
