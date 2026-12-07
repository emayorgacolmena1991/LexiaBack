package com.lexia.api.modules.expedientes.escrituracion.secuencial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.expedientes.caso.BorradorPromocionService;
import com.lexia.api.modules.expedientes.caso.CaseStage;
import com.lexia.api.modules.expedientes.caso.CaseStageRepository;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.MinutaBandejaItem;
import com.lexia.api.modules.expedientes.caso.LegalCase;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.MinutaDraft;
import com.lexia.api.modules.expedientes.escrituracion.core.MinutaDraftRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.ObservacionesPorDocumento;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleObservationRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleStudyRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleStudyRepository.EstudioResumen;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFile;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFileRepository;
import com.lexia.api.modules.expedientes.escrituracion.secuencial.ExpedienteEstadoService.ResumenEscrituracion;
import com.lexia.api.modules.expedientes.minutas.DatosBiessStore;
import com.lexia.api.modules.expedientes.minutas.MinutaGenerationService;
import com.lexia.api.modules.expedientes.proceso.ProcessStageDef;
import com.lexia.api.modules.expedientes.proceso.ProcessStageDefRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore;
import com.lexia.api.modules.notary.NotaryRemision;
import com.lexia.api.modules.notary.NotaryRemisionRepository;
import com.lexia.api.modules.notary.NotaryTenantProfile;
import com.lexia.api.modules.notary.NotaryTenantProfileRepository;
import java.time.Instant;
import java.util.ArrayList;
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

/**
 * Pestaña de la bandeja (flujo) con los datos del lote. Las reglas son las que el front aplicaba
 * con flujoDe, clasificarFlujo y los tres endpoints por fila.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class ResumenEscrituracionTest {

  @Mock private AuthorizationService authorization;
  @Mock private LegalCaseRepository legalCases;
  @Mock private WritingFileRepository writingFiles;
  @Mock private MinutaDraftRepository minutaDrafts;
  @Mock private TitleStudyRepository titleStudies;
  @Mock private com.lexia.api.modules.expedientes.escrituracion.core.TitleObservationRepository titleObservations;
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
  private final UUID notaria = UUID.randomUUID();

  private final ProcessStageDef d1 = def("e1", 1, "Recepción e ingesta");
  private final ProcessStageDef d2 = def("e2", 2, "Estudio de título");
  private final ProcessStageDef d3 = def("e3", 3, "Subsanación");
  private final ProcessStageDef d4 = def("e4", 4, "Minutas");

  private final List<LegalCase> casos = new ArrayList<>();
  private final List<CaseStage> etapas = new ArrayList<>();
  private final List<WritingFile> archivos = new ArrayList<>();
  private final List<MinutaDraft> borradores = new ArrayList<>();
  private final List<EstudioResumen> estudios = new ArrayList<>();
  private final List<UUID> conDatos = new ArrayList<>();
  private final List<UUID> estudiosConAbiertas = new ArrayList<>();
  private final List<NotaryRemision> remisiones = new ArrayList<>();
  private boolean puedeVerRemisiones = true;

  @BeforeEach
  void limpiar() {
    puedeVerRemisiones = true;
  }

  @Test
  void notariaCuandoLaUltimaRemisionNoEstaDevuelta() {
    LegalCase c = caso(d2, false);
    archivo(c, "PROCESO_REGULAR");
    remision(c, tenant, "EN_REVISION");

    ResumenEscrituracion r = ejecutar().get(c.getId());

    assertThat(r.flujo()).isEqualTo("notaria");
    assertThat(r.notariaNombre()).isEqualTo("Notaría Pérez");
    assertThat(r.remisionId()).isNotNull();
  }

  @Test
  void devueltaAlBufeteNoEsNotariaYConBorradorEsMinutas() {
    LegalCase c = caso(d1, false);
    WritingFile f = archivo(c, "PROCESO_REGULAR");
    remision(c, tenant, "DEVUELTO_AL_BUFETE");
    borrador(f, "READY", null, "MINUTA_COMPRAVENTA");

    ResumenEscrituracion r = ejecutar().get(c.getId());

    assertThat(r.flujo()).isEqualTo("minutas");
    assertThat(r.minutas()).containsExactly(new MinutaBandejaItem(borradores.get(0).getId(), "MINUTA_COMPRAVENTA"));
  }

  @Test
  void borradorSinDocxNoCuentaComoMinutaGenerada() {
    LegalCase c = caso(d1, false);
    WritingFile f = archivo(c, "PROCESO_REGULAR");
    borrador(f, "DRAFT", null, "MINUTA_COMPRAVENTA");

    ResumenEscrituracion r = ejecutar().get(c.getId());

    assertThat(r.flujo()).isEqualTo("minutas");
    assertThat(r.minutas()).isEmpty();
  }

  @Test
  void regularizacionPendienteEsSubsanacion() {
    LegalCase c = caso(d2, false);
    archivo(c, "PENDIENTE_REGULARIZACION");

    assertThat(ejecutar().get(c.getId()).flujo()).isEqualTo("subsanacion");
  }

  @Test
  void observacionAbiertaEnUltimoEstudioEsSubsanacion() {
    LegalCase c = caso(d2, false);
    WritingFile f = archivo(c, "PROCESO_REGULAR");
    estudio(f, true);

    assertThat(ejecutar().get(c.getId()).flujo()).isEqualTo("subsanacion");
  }

  @Test
  void estudioSinObservacionesAbiertasEsEstudio() {
    LegalCase c = caso(d2, false);
    WritingFile f = archivo(c, "PROCESO_REGULAR");
    estudio(f, false);

    assertThat(ejecutar().get(c.getId()).flujo()).isEqualTo("estudio");
  }

  @Test
  void datosExtraidosSubenALEstudio() {
    LegalCase c = caso(d1, false);
    archivo(c, "PROCESO_REGULAR");
    conDatos.add(c.getId());

    assertThat(ejecutar().get(c.getId()).flujo()).isEqualTo("estudio");
  }

  @Test
  void sinAvanceEsRecepcion() {
    LegalCase c = caso(d1, false);
    archivo(c, "PROCESO_REGULAR");

    ResumenEscrituracion r = ejecutar().get(c.getId());

    assertThat(r.flujo()).isEqualTo("recepcion");
    assertThat(r.remisionId()).isNull();
    assertThat(r.notariaNombre()).isEmpty();
  }

  @Test
  void remisionDeOtroTenantNoCuenta() {
    LegalCase c = caso(d1, false);
    archivo(c, "PROCESO_REGULAR");
    remision(c, UUID.randomUUID(), "EN_REVISION");

    assertThat(ejecutar().get(c.getId()).flujo()).isEqualTo("recepcion");
  }

  @Test
  void sinPermisoDeRemisionNoHayNotaria() {
    LegalCase c = caso(d1, false);
    archivo(c, "PROCESO_REGULAR");
    remision(c, tenant, "EN_REVISION");
    puedeVerRemisiones = false;

    ResumenEscrituracion r = ejecutar().get(c.getId());

    assertThat(r.flujo()).isEqualTo("recepcion");
    assertThat(r.remisionId()).isNull();
  }

  @Test
  void unaTabla_unaConsultaSinImportarCuantosCasos() {
    // Misma forma de datos en ambos lotes (todos con estudio): solo cambia el tamaño.
    for (int i = 0; i < 2; i++) {
      LegalCase c = caso(d2, false);
      estudio(archivo(c, "PROCESO_REGULAR"), true);
    }
    int pocos = consultasDeRepositorios(() -> ejecutar());

    for (int i = 0; i < 4; i++) {
      LegalCase c = caso(d2, false);
      estudio(archivo(c, "PROCESO_REGULAR"), true);
    }
    int muchos = consultasDeRepositorios(() -> ejecutar());

    assertThat(muchos).isEqualTo(pocos);
  }

  /** Ejecuta el lote sobre los casos cargados. */
  private Map<UUID, ResumenEscrituracion> ejecutar() {
    when(caseStages.findByIdInAndTenantId(anyCollection(), eq(tenant))).thenReturn(new ArrayList<>(etapas));
    when(stageDefs.findAllById(anyIterable())).thenReturn(List.of(d1, d2, d3, d4));
    when(stageDefs.findByProcessDefinitionIdInAndTenantIdOrderBySortOrderAsc(anyCollection(), eq(tenant)))
        .thenReturn(List.of(d1, d2, d3, d4));
    when(writingFiles.findByCaseIdInAndTenantIdAndDeletedAtIsNull(anyCollection(), eq(tenant)))
        .thenReturn(new ArrayList<>(archivos));
    when(minutaDrafts.findByWritingFileIdInAndTenantIdOrderByCreatedAtAsc(anyCollection(), eq(tenant)))
        .thenReturn(new ArrayList<>(borradores));
    when(titleStudies.findByWritingFileIdInAndTenantId(anyCollection(), eq(tenant)))
        .thenReturn(new ArrayList<>(estudios));
    when(titleObservations.findTitleStudyIdsConObservacionesAbiertas(eq(tenant), anyCollection()))
        .thenReturn(new ArrayList<>(estudiosConAbiertas));
    when(extractedData.findCaseIdsConDatos(eq(tenant), anyCollection())).thenReturn(new ArrayList<>(conDatos));
    when(notaryRemisiones.findByFirmTenantIdAndFirmLegalCaseIdIn(eq(tenant), anyCollection()))
        .thenReturn(new ArrayList<>(remisiones));
    NotaryTenantProfile perfil = mock(NotaryTenantProfile.class);
    when(perfil.getTenantId()).thenReturn(notaria);
    when(perfil.getOfficialName()).thenReturn("Notaría Pérez");
    when(profiles.findAllById(anyIterable())).thenReturn(List.of(perfil));
    when(authorization.hasPermission(anyString())).thenAnswer(inv -> puedeVerRemisiones);
    return servicio().resumenesEscrituracion(new ArrayList<>(casos), tenant);
  }

  /** Cuenta las llamadas a repositorios hechas por la acción (las de stub ya están fijadas). */
  private int consultasDeRepositorios(Runnable accion) {
    List<Object> repos =
        List.of(caseStages, stageDefs, writingFiles, minutaDrafts, titleStudies, titleObservations,
            extractedData, notaryRemisiones, profiles, authorization);
    int antes = repos.stream().mapToInt(r -> mockingDetails(r).getInvocations().size()).sum();
    accion.run();
    return repos.stream().mapToInt(r -> mockingDetails(r).getInvocations().size()).sum() - antes;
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

  private LegalCase caso(ProcessStageDef etapa, boolean producto) {
    LegalCase c = mock(LegalCase.class);
    UUID id = UUID.randomUUID();
    when(c.getId()).thenReturn(id);
    when(c.getProcessDefinitionId()).thenReturn(proceso);
    when(c.getProductCode()).thenReturn(producto ? "VH" : null);
    if (etapa != null) {
      CaseStage stage = mock(CaseStage.class);
      UUID stageId = UUID.randomUUID();
      when(stage.getId()).thenReturn(stageId);
      UUID defId = etapa.getId();
      when(stage.getStageDefId()).thenReturn(defId);
      etapas.add(stage);
      when(c.getCurrentStageId()).thenReturn(stageId);
    }
    casos.add(c);
    return c;
  }

  private WritingFile archivo(LegalCase c, String regularizacion) {
    WritingFile f = mock(WritingFile.class);
    when(f.getId()).thenReturn(UUID.randomUUID());
    UUID caseId = c.getId();
    when(f.getCaseId()).thenReturn(caseId);
    when(f.getEstadoRegularizacion()).thenReturn(regularizacion);
    archivos.add(f);
    return f;
  }

  private void borrador(WritingFile f, String status, String storagePath, String templateKind) {
    MinutaDraft m = mock(MinutaDraft.class);
    when(m.getId()).thenReturn(UUID.randomUUID());
    UUID fileId = f.getId();
    when(m.getWritingFileId()).thenReturn(fileId);
    when(m.getStatus()).thenReturn(status);
    when(m.getStoragePath()).thenReturn(storagePath);
    when(m.getTemplateKind()).thenReturn(templateKind);
    borradores.add(m);
  }

  private void estudio(WritingFile f, boolean observacionesAbiertas) {
    EstudioResumen s = mock(EstudioResumen.class);
    UUID id = UUID.randomUUID();
    when(s.getId()).thenReturn(id);
    UUID fileId = f.getId();
    when(s.getWritingFileId()).thenReturn(fileId);
    when(s.getCreatedAt()).thenReturn(Instant.now());
    estudios.add(s);
    if (observacionesAbiertas) {
      estudiosConAbiertas.add(id);
    }
  }

  private void remision(LegalCase c, UUID tenantRemision, String estado) {
    NotaryRemision r = mock(NotaryRemision.class);
    when(r.getId()).thenReturn(UUID.randomUUID());
    when(r.getFirmTenantId()).thenReturn(tenantRemision);
    UUID caseId = c.getId();
    when(r.getFirmLegalCaseId()).thenReturn(caseId);
    when(r.getEstado()).thenReturn(estado);
    when(r.getNotaryTenantId()).thenReturn(notaria);
    when(r.getEmitidoEn()).thenReturn(Instant.now());
    remisiones.add(r);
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
