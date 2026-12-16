package com.lexia.api.modules.expedientes.escrituracion.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.expedientes.documentos.DocumentoTextoOcr;
import com.lexia.api.modules.expedientes.documentos.DocumentoTextoOcrRepository;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorrador;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorradorStore;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import com.lexia.api.modules.ia.llm.ExpedienteCompletoLlmService;
import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore;
import com.lexia.api.modules.ia.ocr.OcrSessionCacheService;
import com.lexia.api.modules.identity.AuthorizationService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Caso promovido: el OCR que recibe la IA incluye los documentos de su borrador de origen. */
@ExtendWith(MockitoExtension.class)
class IaAnalysisServiceOcrPromovidoTest {

  private static final UUID TENANT = UUID.fromString("b1000000-0000-7000-8000-000000000001");
  private static final UUID USER = UUID.fromString("c1000000-0000-7000-8000-000000000001");
  private static final UUID CASO = UUID.fromString("85520bc1-6b8c-49f1-9f69-ee517c54e5f6");
  private static final UUID DRAFT = UUID.fromString("fe27dfe8-6c4a-4505-92e1-e4bb59d33a11");

  @Mock private LegalCaseRepository legalCases;
  @Mock private ExpedienteBorradorStore borradores;
  @Mock private WritingFileRepository writingFiles;
  @Mock private TitleStudyRepository titleStudies;
  @Mock private TitleObservationRepository titleObservations;
  @Mock private ExtractedDataRepository extractedData;
  @Mock private DocumentoTextoOcrRepository documentoTextoOcr;
  @Mock private OcrSessionCacheService ocrCache;
  @Mock private ExpedienteCompletoLlmService llm;
  @Mock private DocumentosExtraidosStore documentos;
  @Mock private AuthorizationService authorization;
  @Mock private ObservacionesPorDocumento observacionesPorDocumento;

  private IaAnalysisService service;

  @BeforeEach
  void setUp() {
    AuthContext.set(new AuthPrincipal(USER, UUID.randomUUID(), TENANT, UUID.randomUUID()));
    service =
        new IaAnalysisService(
            legalCases,
            borradores,
            writingFiles,
            titleStudies,
            titleObservations,
            extractedData,
            documentoTextoOcr,
            ocrCache,
            llm,
            documentos,
            authorization,
            new ObjectMapper(),
            observacionesPorDocumento);
  }

  @AfterEach
  void clearAuth() {
    AuthContext.clear();
  }

  @Test
  void casoPromovidoRecibeDocumentosDelBorradorSinRepetirElMismoTexto() {
    when(borradores.findByPromotedCaseId(CASO, TENANT))
        .thenReturn(Optional.of(ExpedienteBorrador.loaded(DRAFT, TENANT, null, "SUSTITUCION_HIPOTECA", "GUAYAQUIL", "DIGITAL_SEPARADO")));
    when(documentoTextoOcr.findByIdExpedienteOrderByCreatedAtAsc(CASO.toString()))
        .thenReturn(List.of(fila(CASO.toString(), "doc-poder", "PODER", "TEXTO PODER")));
    when(documentoTextoOcr.findByIdExpedienteOrderByCreatedAtAsc(DRAFT.toString()))
        .thenReturn(
            List.of(
                fila(DRAFT.toString(), "DOC-1", "PODER", "TEXTO PODER"),
                fila(DRAFT.toString(), "DOC-2", "AVALUO", "TEXTO AVALUO"),
                fila(DRAFT.toString(), "consolidado", "CONSOLIDADO", "TEXTO TODOS")));

    String marcado = service.loadOcrMarcado(CASO, true, null);

    assertTrue(marcado.contains("TEXTO PODER"));
    assertTrue(marcado.contains("TEXTO AVALUO"));
    assertFalse(marcado.contains("TEXTO TODOS"));
    assertEquals(1, marcado.split("TEXTO PODER", -1).length - 1);
  }

  @Test
  void casoSinBorradorDeOrigenUsaSoloSusDocumentos() {
    when(borradores.findByPromotedCaseId(CASO, TENANT)).thenReturn(Optional.empty());
    when(documentoTextoOcr.findByIdExpedienteOrderByCreatedAtAsc(CASO.toString()))
        .thenReturn(List.of(fila(CASO.toString(), "doc-poder", "PODER", "TEXTO PODER")));

    String marcado = service.loadOcrMarcado(CASO, true, null);

    assertTrue(marcado.contains("TEXTO PODER"));
  }

  private static DocumentoTextoOcr fila(String expediente, String idDocumento, String tipo, String texto) {
    DocumentoTextoOcr row = new DocumentoTextoOcr();
    row.setIdExpediente(expediente);
    row.setIdDocumento(idDocumento);
    row.setTipoDocumento(tipo);
    row.setTextoOcr(texto);
    return row;
  }
}
