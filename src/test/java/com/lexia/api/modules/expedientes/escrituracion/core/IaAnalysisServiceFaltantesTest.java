package com.lexia.api.modules.expedientes.escrituracion.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService.Resolucion;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DocumentoExtraido;
import com.lexia.api.modules.ia.ocr.OcrExpedienteTexto.DocOcr;
import java.util.List;
import java.util.Map;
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

  @Test
  void codigoDeTipoExactoCuentaAunqueLaEtiquetaSeaOtra() {
    Set<String> presentes =
        IaAnalysisService.tiposPresentes(
            List.of(),
            List.of(new DocumentoExtraido("d", "HISTORIA_DOMINIO", "historia", Map.of())),
            List.of(requisito("HISTORIA_DOMINIO")));

    assertTrue(presentes.contains("HISTORIA_DOMINIO"));
  }

  /** Caso 4: PDF combinado; la cédula de Erika cuenta para Erika y no para la otra compareciente. */
  @Test
  void cedulaConNumeroCuentaSoloParaSuPersona() {
    List<RequisitoAplicable> requisitos =
        List.of(
            porPersona("CEDULA", "c-erika"),
            porPersona("CEDULA", "c-otra"),
            requisito("HISTORIA_DOMINIO"));
    Resolucion resolucion = new Resolucion("VIV_TERMINADA_IND", "GUAYAQUIL", true, List.of(), requisitos, List.of());
    List<DocOcr> cabeceras = List.of(new DocOcr("d1", "EXPEDIENTE_FISICO_ESCANEADO", "combinado.pdf", null));
    List<DocumentoExtraido> extraidos =
        List.of(
            new DocumentoExtraido("d1", "CEDULA", "cédula", Map.of("numeroIdentificacion", "0912345678")),
            new DocumentoExtraido("d1", "HISTORIA_DOMINIO", "historia", Map.of()));
    Map<String, String> identificaciones = Map.of("c-erika", "0912345678", "c-otra", "1798765432");

    List<String> faltan =
        IaAnalysisService.faltantes(resolucion, cabeceras, extraidos, identificaciones).stream()
            .map(r -> r.tipo() + "|" + r.comparecienteId())
            .toList();

    assertEquals(List.of("CEDULA|c-otra"), faltan);
  }

  /** Respuesta vieja: la etiqueta combinada no trae números; cuenta el tipo para todas las personas. */
  @Test
  void respuestaSinNumeroNoDejaCedulasFaltantesPorPersona() {
    List<RequisitoAplicable> requisitos =
        List.of(porPersona("CEDULA", "c-erika"), porPersona("CEDULA", "c-otra"));
    Resolucion resolucion = new Resolucion("VIV_TERMINADA_IND", "GUAYAQUIL", true, List.of(), requisitos, List.of());
    List<DocumentoExtraido> extraidos =
        List.of(new DocumentoExtraido("d1", "CÉDULA + HISTORIA_DOMINIO", null, Map.of()));

    assertTrue(
        IaAnalysisService.faltantes(
                resolucion, List.of(), extraidos, Map.of("c-erika", "0912345678", "c-otra", "1798765432"))
            .isEmpty());
  }

  private static RequisitoAplicable porPersona(String tipo, String comparecienteId) {
    return new RequisitoAplicable(tipo, tipo, true, true, true, null, null, "ALL", 0, 0, comparecienteId);
  }

  private static RequisitoAplicable requisito(String tipo) {
    return new RequisitoAplicable(tipo, tipo, true, true, false, null, null, "ALL", 0, 0);
  }
}
