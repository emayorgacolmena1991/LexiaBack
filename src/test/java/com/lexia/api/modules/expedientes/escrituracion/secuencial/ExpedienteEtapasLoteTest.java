package com.lexia.api.modules.expedientes.escrituracion.secuencial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.expedientes.caso.BorradorPromocionService;
import com.lexia.api.modules.expedientes.caso.CaseStage;
import com.lexia.api.modules.expedientes.caso.CaseStageRepository;
import com.lexia.api.modules.expedientes.caso.LegalCase;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.MinutaDraft;
import com.lexia.api.modules.expedientes.escrituracion.core.MinutaDraftRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.ObservacionesPorDocumento;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleObservationRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleStudyRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFile;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFileRepository;
import com.lexia.api.modules.expedientes.escrituracion.secuencial.ExpedienteEstadoService.EtapaOperativa;
import com.lexia.api.modules.expedientes.minutas.DatosBiessStore;
import com.lexia.api.modules.expedientes.minutas.MinutaGenerationService;
import com.lexia.api.modules.expedientes.proceso.ProcessStageDef;
import com.lexia.api.modules.expedientes.proceso.ProcessStageDefRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.notary.NotaryRemision;
import com.lexia.api.modules.notary.NotaryRemisionRepository;
import com.lexia.api.modules.notary.NotaryTenantProfileRepository;
import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/** Etapa operativa en lote: mismo resultado que la regla del caso individual, sin consulta por caso. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ExpedienteEtapasLoteTest {

  @Mock private AuthorizationService authorization;
  @Mock private LegalCaseRepository legalCases;
  @Mock private WritingFileRepository writingFiles;
  @Mock private MinutaDraftRepository minutaDrafts;
  @Mock private TitleStudyRepository titleStudies;
  @Mock private TitleObservationRepository titleObservations;
  @Mock private ExtractedDataRepository extractedData;
  @Mock private DatosBiessStore datosBiess;
  @Mock private DocumentosExtraidosStore documentos;
  @Mock private MinutaGenerationService minutas;
  @Mock private CaseStageRepository caseStages;
  @Mock private ProcessStageDefRepository stageDefs;
  @Mock private ObservacionesPorDocumento porDocumento;
  @Mock private NotaryRemisionRepository notaryRemisiones;
  @Mock private NotaryTenantProfileRepository profiles;
  @Mock private BorradorPromocionService promocion;

  private final UUID tenant = UUID.randomUUID();
  private final UUID proceso = UUID.randomUUID();

  private final ProcessStageDef d1 = def("e1", 1, "Recepción e ingesta");
  private final ProcessStageDef d2 = def("e2", 2, "Estudio de título");
  private final ProcessStageDef d3 = def("e3", 3, "Subsanación");
  private final ProcessStageDef d4 = def("e4", 4, "Minutas");

  private final LegalCase recepcion = caso();
  private final LegalCase estudio = caso();
  private final LegalCase subsanacion = caso();
  private final LegalCase casoMinutas = caso();
  private final LegalCase notaria = caso();
  private final LegalCase sinEtapa = caso();

  private final WritingFile archivoMinutas = mock(WritingFile.class);

  private final Map<UUID, EtapaOperativa> esperado =
      Map.of(
          recepcion.getId(), new EtapaOperativa("e1", "Recepción e ingesta"),
          estudio.getId(), new EtapaOperativa("e2", "Estudio de título"),
          subsanacion.getId(), new EtapaOperativa("e3", "Subsanación"),
          casoMinutas.getId(), new EtapaOperativa("e4", "Minutas"),
          notaria.getId(), new EtapaOperativa("notary", "Notaría"),
          sinEtapa.getId(), new EtapaOperativa("e1", "Recepción e ingesta"));

  private List<LegalCase> todos() {
    return List.of(recepcion, estudio, subsanacion, casoMinutas, notaria, sinEtapa);
  }

  @BeforeEach
  void preparar() {
    UUID etapaRecepcion = UUID.randomUUID();
    UUID etapaEstudio = UUID.randomUUID();
    UUID etapaSubsanacion = UUID.randomUUID();
    CaseStage sRecepcion = stageFila(etapaRecepcion, d1);
    CaseStage sEstudio = stageFila(etapaEstudio, d2);
    CaseStage sSubsanacion = stageFila(etapaSubsanacion, d3);

    when(recepcion.getCurrentStageId()).thenReturn(etapaRecepcion);
    when(casoMinutas.getCurrentStageId()).thenReturn(etapaRecepcion);
    when(estudio.getCurrentStageId()).thenReturn(etapaEstudio);
    when(notaria.getCurrentStageId()).thenReturn(etapaEstudio);
    when(subsanacion.getCurrentStageId()).thenReturn(etapaSubsanacion);
    when(sinEtapa.getCurrentStageId()).thenReturn(null);

    when(caseStages.findByIdInAndTenantId(anyCollection(), eq(tenant)))
        .thenReturn(List.of(sRecepcion, sEstudio, sSubsanacion));
    when(stageDefs.findAllById(anyIterable())).thenReturn(List.of(d1, d2, d3));
    when(stageDefs.findByProcessDefinitionIdInAndTenantIdOrderBySortOrderAsc(
            anyCollection(), eq(tenant)))
        .thenReturn(List.of(d1, d2, d3, d4));

    UUID idArchivoMinutas = UUID.randomUUID();
    UUID idCasoMinutas = casoMinutas.getId();
    when(archivoMinutas.getId()).thenReturn(idArchivoMinutas);
    when(archivoMinutas.getCaseId()).thenReturn(idCasoMinutas);
    when(writingFiles.findByCaseIdInAndTenantIdAndDeletedAtIsNull(anyCollection(), eq(tenant)))
        .thenReturn(List.of(archivoMinutas));
    MinutaDraft borrador = mock(MinutaDraft.class);
    when(borrador.getWritingFileId()).thenReturn(idArchivoMinutas);
    when(minutaDrafts.findByWritingFileIdInAndTenantIdOrderByCreatedAtAsc(anyCollection(), eq(tenant)))
        .thenReturn(List.of(borrador));
    when(titleStudies.findByWritingFileIdInAndTenantId(anyCollection(), eq(tenant)))
        .thenReturn(List.of());
    UUID idNotaria = notaria.getId();
    NotaryRemision remision = mock(NotaryRemision.class);
    when(remision.getFirmTenantId()).thenReturn(tenant);
    when(remision.getFirmLegalCaseId()).thenReturn(idNotaria);
    when(notaryRemisiones.findByFirmTenantIdAndFirmLegalCaseIdIn(eq(tenant), anyCollection()))
        .thenReturn(List.of(remision));
  }

  @Test
  void loteDaLaEtapaDeCadaTipoDeExpediente() {
    Map<UUID, EtapaOperativa> lote = servicio().etapasOperativasDeCasos(todos(), tenant);

    assertThat(lote).containsExactlyInAnyOrderEntriesOf(esperado);
  }

  @Test
  void casoIndividualCoincideConElLote() {
    ExpedienteEstadoService servicio = servicio();
    Map<UUID, EtapaOperativa> lote = servicio.etapasOperativasDeCasos(todos(), tenant);

    for (LegalCase legalCase : todos()) {
      assertThat(servicio.etapaOperativa(legalCase, tenant)).isEqualTo(lote.get(legalCase.getId()));
    }
  }

  @Test
  void idsCargaLosCasosDelTenantYDevuelveLaMismaEtapa() {
    List<UUID> ids = todos().stream().map(LegalCase::getId).toList();
    when(legalCases.findByIdInAndTenantIdAndDeletedAtIsNull(anyCollection(), eq(tenant)))
        .thenReturn(todos());

    Map<UUID, EtapaOperativa> porIds = servicio().etapasOperativas(ids, tenant);

    assertThat(porIds).containsExactlyInAnyOrderEntriesOf(esperado);
    verify(legalCases).findByIdInAndTenantIdAndDeletedAtIsNull(ids, tenant);
  }

  @Test
  void unaConsultaPorTablaYNingunaPorCaso() {
    servicio().etapasOperativasDeCasos(todos(), tenant);

    verify(notaryRemisiones, times(1)).findByFirmTenantIdAndFirmLegalCaseIdIn(eq(tenant), anyCollection());
    verify(caseStages, times(1)).findByIdInAndTenantId(anyCollection(), eq(tenant));
    verify(stageDefs, times(1)).findAllById(anyIterable());
    verify(stageDefs, times(1))
        .findByProcessDefinitionIdInAndTenantIdOrderBySortOrderAsc(anyCollection(), eq(tenant));
    verify(writingFiles, times(1))
        .findByCaseIdInAndTenantIdAndDeletedAtIsNull(anyCollection(), eq(tenant));
    verify(minutaDrafts, times(1))
        .findByWritingFileIdInAndTenantIdOrderByCreatedAtAsc(anyCollection(), eq(tenant));
    verify(titleStudies, times(1)).findByWritingFileIdInAndTenantId(anyCollection(), eq(tenant));
    verify(stageDefs, never()).findById(any());
    verify(legalCases, never()).findByIdAndTenantIdAndDeletedAtIsNull(any(), any());
  }

  @Test
  void remisionesSePidenAlTenantActual() {
    UUID otroTenant = UUID.randomUUID();
    UUID idRecepcion = recepcion.getId();
    NotaryRemision ajena = mock(NotaryRemision.class);
    when(ajena.getFirmTenantId()).thenReturn(otroTenant);
    when(ajena.getFirmLegalCaseId()).thenReturn(idRecepcion);
    when(notaryRemisiones.findByFirmTenantIdAndFirmLegalCaseIdIn(eq(otroTenant), anyCollection()))
        .thenReturn(List.of(ajena));

    Map<UUID, EtapaOperativa> lote = servicio().etapasOperativasDeCasos(todos(), tenant);

    verify(notaryRemisiones).findByFirmTenantIdAndFirmLegalCaseIdIn(eq(tenant), anyCollection());
    assertThat(lote.get(idRecepcion).code()).isEqualTo("e1");
  }

  private ExpedienteEstadoService servicio() {
    return new ExpedienteEstadoService(
        authorization,
        legalCases,
        writingFiles,
        minutaDrafts,
        titleStudies,
        titleObservations,
        extractedData,
        datosBiess,
        documentos,
        minutas,
        caseStages,
        stageDefs,
        porDocumento,
        notaryRemisiones,
        promocion,
        profiles);
  }

  private LegalCase caso() {
    LegalCase legalCase = mock(LegalCase.class);
    when(legalCase.getId()).thenReturn(UUID.randomUUID());
    when(legalCase.getProcessDefinitionId()).thenReturn(proceso);
    when(legalCase.getProductCode()).thenReturn(null);
    return legalCase;
  }

  private CaseStage stageFila(UUID id, ProcessStageDef def) {
    CaseStage stage = mock(CaseStage.class);
    UUID defId = def.getId();
    when(stage.getId()).thenReturn(id);
    when(stage.getStageDefId()).thenReturn(defId);
    return stage;
  }

  private ProcessStageDef def(String code, int orden, String label) {
    ProcessStageDef def = mock(ProcessStageDef.class);
    when(def.getId()).thenReturn(UUID.randomUUID());
    when(def.getProcessDefinitionId()).thenReturn(proceso);
    when(def.getCode()).thenReturn(code);
    when(def.getSortOrder()).thenReturn(orden);
    when(def.getLabel()).thenReturn(label);
    return def;
  }
}
