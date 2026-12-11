package com.lexia.api.modules.expedientes.escrituracion.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorrador;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorradorStore;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import com.lexia.api.modules.expedientes.documentos.DocumentoTextoOcrRepository;
import com.lexia.api.modules.ia.llm.ExpedienteCompletoLlmService;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DatosExtraidos;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Dictamen;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Observacion;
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

/** Promoción: el estudio IA del borrador queda en el expediente (regla, evidencia, revisión). */
@ExtendWith(MockitoExtension.class)
class IaAnalysisServiceCopiaBorradorTest {

  private static final UUID TENANT = UUID.fromString("b1000000-0000-7000-8000-000000000001");
  private static final UUID USER = UUID.fromString("c1000000-0000-7000-8000-000000000001");
  private static final UUID DRAFT = UUID.fromString("3c68d00a-019a-456f-abfa-d1b117f45181");
  private static final UUID CASO = UUID.fromString("aaaaaaaa-bbbb-4ccc-8ddd-eeeeeeeeeeee");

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

  private final ObjectMapper objectMapper = new ObjectMapper();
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
            objectMapper,
            observacionesPorDocumento);
  }

  @AfterEach
  void clearAuth() {
    AuthContext.clear();
  }

  @Test
  void copiaDictamenYObservacionesConReglaEvidenciaYRevision() throws Exception {
    Observacion obs =
        new Observacion(
            "FALTANTE_PREDIAL", "MEDIUM", "Falta predial", null, List.of(), "PREDIAL",
            "R19", "Predial no visible", 0.8, true, Observacion.TIPO_FALTANTE);
    ExpedienteBorrador borrador = borradorConEstudio(new Dictamen("WITH_OBSERVATIONS", "Revisar", List.of(obs)));

    when(writingFiles.findByCaseIdAndTenantIdAndDeletedAtIsNull(CASO, TENANT))
        .thenReturn(Optional.of(WritingFile.create(TENANT, CASO)));
    when(titleStudies.save(any(TitleStudy.class))).thenAnswer(inv -> inv.getArgument(0));

    service.copiarEstudioDeBorrador(TENANT, borrador, CASO);

    ArgumentCaptor<TitleObservation> guardada = ArgumentCaptor.forClass(TitleObservation.class);
    verify(titleObservations).save(guardada.capture());
    TitleObservation fila = guardada.getValue();
    assertEquals("R19", fila.getRegla());
    assertEquals("Predial no visible", fila.getEvidencia());
    assertTrue(fila.isRequiereRevision());
    verify(titleStudies, atLeastOnce()).save(any(TitleStudy.class));
  }

  @Test
  void sinArchivoDeEscrituraFallaYNoGuardaNada() {
    ExpedienteBorrador borrador = borradorConEstudio(new Dictamen("APPROVED", "ok", List.of()));
    when(writingFiles.findByCaseIdAndTenantIdAndDeletedAtIsNull(CASO, TENANT))
        .thenReturn(Optional.empty());

    assertThrows(
        ApiException.class, () -> service.copiarEstudioDeBorrador(TENANT, borrador, CASO));
    verify(titleStudies, never()).save(any(TitleStudy.class));
  }

  @Test
  void borradorSinEstudioNoHaceNada() {
    ExpedienteBorrador borrador =
        ExpedienteBorrador.loaded(DRAFT, TENANT, null, "VIV_HIPOTECADA_BIESS", "DAULE", "DIGITAL_SEPARADO");

    service.copiarEstudioDeBorrador(TENANT, borrador, CASO);

    verify(writingFiles, never()).findByCaseIdAndTenantIdAndDeletedAtIsNull(any(), any());
  }

  private ExpedienteBorrador borradorConEstudio(Dictamen dictamen) {
    try {
      ExpedienteBorrador borrador =
          ExpedienteBorrador.loaded(DRAFT, TENANT, null, "VIV_HIPOTECADA_BIESS", "DAULE", "DIGITAL_SEPARADO");
      borrador.setDatosExtraidos(
          objectMapper.writeValueAsString(
              new ProcesarExpedienteCompletoResult(
                  DRAFT,
                  "VIV_HIPOTECADA_BIESS",
                  "biess.v1",
                  List.of(),
                  new DatosExtraidos(null, null, null),
                  dictamen)));
      return borrador;
    } catch (com.fasterxml.jackson.core.JsonProcessingException e) {
      throw new IllegalStateException(e);
    }
  }
}
