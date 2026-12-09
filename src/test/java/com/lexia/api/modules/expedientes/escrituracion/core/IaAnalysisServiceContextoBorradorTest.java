package com.lexia.api.modules.expedientes.escrituracion.core;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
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
import com.lexia.api.modules.expedientes.escrituracion.core.IaAnalysisDtos.AnalysisRequestDTO;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService.Resolucion;
import com.lexia.api.modules.ia.llm.AnalisisDocumentoService.ExtraccionExpedienteCompleto;
import com.lexia.api.modules.ia.llm.ExpedienteCompletoLlmService;
import com.lexia.api.modules.ia.llm.ExpedienteCompletoLlmService.Ejecucion;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DatosExtraidos;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Dictamen;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Persona;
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
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** Fase 2: el borrador (persistido=false) también recibe requisitos y partes en el contexto. */
@ExtendWith(MockitoExtension.class)
class IaAnalysisServiceContextoBorradorTest {

  private static final UUID TENANT = UUID.fromString("b1000000-0000-7000-8000-000000000001");
  private static final UUID USER = UUID.fromString("c1000000-0000-7000-8000-000000000001");
  private static final UUID DRAFT = UUID.fromString("3c68d00a-019a-456f-abfa-d1b117f45181");
  private static final String PRODUCTO = "VIV_HIPOTECADA_BIESS";
  private static final String CANTON = "DAULE";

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
  @Mock private RequisitosService requisitos;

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
            org.mockito.Mockito.mock(ObservacionesPorDocumento.class));
    service.setRequisitosService(requisitos);
  }

  @AfterEach
  void clearAuth() {
    AuthContext.clear();
  }

  @Test
  void borradorSinEstudioPrevioLlevaRequisitosConVigencia() {
    ExpedienteBorrador borrador =
        ExpedienteBorrador.loaded(DRAFT, TENANT, null, PRODUCTO, CANTON, "DIGITAL_SEPARADO");
    when(borradores.find(DRAFT, TENANT)).thenReturn(Optional.of(borrador));
    stubOcr();
    when(requisitos.resolverExpediente(TENANT, null, PRODUCTO, CANTON))
        .thenReturn(
            new Resolucion(
                PRODUCTO,
                CANTON,
                true,
                List.of(),
                List.of(
                    new RequisitoAplicable(
                        "HISTORIA_DOMINIO", "Certificado historia", true, false, false, null, null,
                        CANTON, 60, 1, null)),
                List.of()));
    when(llm.ejecutar(any(), anyString(), eq(PRODUCTO), eq(CANTON), anyString(), any())).thenReturn(ejecucionVacia());

    service.analizarExpedienteConPromptProducto(DRAFT, new AnalysisRequestDTO(false, DRAFT.toString()));

    ArgumentCaptor<String> ctx = ArgumentCaptor.forClass(String.class);
    verify(llm).ejecutar(any(), anyString(), eq(PRODUCTO), eq(CANTON), ctx.capture(), any());
    assertTrue(ctx.getValue().contains("REQUISITOS APLICABLES"), ctx.getValue());
    assertTrue(ctx.getValue().contains("- HISTORIA_DOMINIO (vigencia 60 días)"), ctx.getValue());
  }

  @Test
  void borradorConEstudioPrevioLlevaSusPartes() throws Exception {
    ExpedienteBorrador borrador =
        ExpedienteBorrador.loaded(DRAFT, TENANT, null, PRODUCTO, CANTON, "DIGITAL_SEPARADO");
    ProcesarExpedienteCompletoResult previo =
        new ProcesarExpedienteCompletoResult(
            DRAFT,
            PRODUCTO,
            "biess.v1",
            List.of(),
            new DatosExtraidos(
                new Persona("ARÉVALO TORRES MARÍA LUCÍA", "1712345675", "SOLTERA"),
                new Persona("PAREDES LUNA JORGE ENRIQUE", "1023456781", "SOLTERO"),
                null),
            null);
    borrador.setDatosExtraidos(new ObjectMapper().writeValueAsString(previo));
    when(borradores.find(DRAFT, TENANT)).thenReturn(Optional.of(borrador));
    stubOcr();
    when(requisitos.resolverExpediente(TENANT, null, PRODUCTO, CANTON))
        .thenReturn(Resolucion.vacia(PRODUCTO, CANTON));
    when(llm.ejecutar(any(), anyString(), eq(PRODUCTO), eq(CANTON), anyString(), any())).thenReturn(ejecucionVacia());

    // force: no reutiliza el estudio previo y sí llama al LLM.
    service.analizarExpedienteConPromptProducto(DRAFT, new AnalysisRequestDTO(true, DRAFT.toString()));

    ArgumentCaptor<String> ctx = ArgumentCaptor.forClass(String.class);
    verify(llm).ejecutar(any(), anyString(), eq(PRODUCTO), eq(CANTON), ctx.capture(), any());
    assertTrue(ctx.getValue().contains("COMPARECIENTES:"), ctx.getValue());
    assertTrue(
        ctx.getValue().contains("- ARÉVALO TORRES MARÍA LUCÍA (1712345675) parte=COMPRADOR"),
        ctx.getValue());
    assertTrue(ctx.getValue().contains("parte=VENDEDOR"), ctx.getValue());
  }

  private void stubOcr() {
    when(ocrCache.listResults(anyString())).thenReturn(List.of());
    DocumentoTextoOcr ocr = new DocumentoTextoOcr();
    ocr.setIdDocumento("doc-1");
    ocr.setTipoDocumento("CEDULA");
    ocr.setTextoOcr("Cedula 1712345675");
    when(documentoTextoOcr.findByIdExpedienteOrderByCreatedAtAsc(anyString())).thenReturn(List.of(ocr));
  }

  private static Ejecucion ejecucionVacia() {
    return new Ejecucion(
        "biess.v1",
        ExtraccionExpedienteCompleto.ok(
            new ProcesarExpedienteCompletoPayload(
                List.of(),
                new DatosExtraidos(null, null, null),
                new Dictamen("APPROVED", "Sin observaciones", List.of()))));
  }
}
