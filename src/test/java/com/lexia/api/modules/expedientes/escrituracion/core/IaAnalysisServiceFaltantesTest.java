package com.lexia.api.modules.expedientes.escrituracion.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService.Resolucion;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DocumentoExtraido;
import com.lexia.api.modules.ia.ocr.OcrExpedienteTexto.DocOcr;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Faltantes: un PDF combinado cuenta como presentes los documentos que la IA identificó en él. */
class IaAnalysisServiceFaltantesTest {

  @Test
  void pdfCombinadoConCedulaHistoriaYAvaluoNoGeneraFaltantesDeEsosTipos() {
    List<DocOcr> cabeceras = List.of(new DocOcr("doc-1", "EXPEDIENTE_FISICO_ESCANEADO", "combinado.pdf", null));
    List<DocumentoExtraido> extraidos =
        List.of(new DocumentoExtraido("doc-1", "CÉDULA + HISTORIA_DOMINIO + AVALUO", "resumen", null));
    List<RequisitoAplicable> requisitos =
        List.of(
            requisito("CEDULA"),
            requisito("PAPELETA"),
            requisito("HISTORIA_DOMINIO"),
            requisito("AVALUO"));
    Resolucion resolucion = new Resolucion("VIV_TERMINADA_IND", "GUAYAQUIL", true, List.of(), requisitos, List.of());

    Set<String> presentes = IaAnalysisService.tiposPresentes(cabeceras, extraidos, requisitos);
    List<String> faltan =
        resolucion.obligatoriosSinDocumento(presentes).stream().map(RequisitoAplicable::tipo).toList();

    assertTrue(presentes.containsAll(List.of("CEDULA", "HISTORIA_DOMINIO", "AVALUO")));
    assertEquals(List.of("PAPELETA"), faltan);
  }

  @Test
  void certificadoDeVotacionCuentaComoPapeleta() {
    Set<String> presentes =
        IaAnalysisService.tiposPresentes(
            List.of(),
            List.of(new DocumentoExtraido("d", "CEDULA DE CIUDADANÍA Y CERTIFICADO DE VOTACIÓN", null, null)),
            List.of(requisito("CEDULA"), requisito("PAPELETA")));

    assertTrue(presentes.containsAll(List.of("CEDULA", "PAPELETA")));
  }

  @Test
  void tipoDelOcrDeCadaDocumentoEnviadoCuentaComoPresente() {
    Set<String> presentes =
        IaAnalysisService.tiposPresentes(
            List.of(new DocOcr("d1", "ESCRITURA_ANTECEDENTE", null, null)),
            List.of(),
            List.of(requisito("ESCRITURA_ANTECEDENTE")));

    assertTrue(presentes.contains("ESCRITURA_ANTECEDENTE"));
  }

  @Test
  void etiquetaSinEseDocumentoNoCuentaComoPresente() {
    Set<String> presentes =
        IaAnalysisService.tiposPresentes(
            List.of(),
            List.of(new DocumentoExtraido("d", "ESCRITURA DE COMPRAVENTA E HIPOTECA", null, null)),
            List.of(requisito("HISTORIA_DOMINIO")));

    assertFalse(presentes.contains("HISTORIA_DOMINIO"));
  }

  private static RequisitoAplicable requisito(String tipo) {
    return new RequisitoAplicable(tipo, tipo, true, true, false, null, null, "ALL", 0, 0);
  }
}
