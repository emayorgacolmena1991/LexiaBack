package com.lexia.api.modules.expedientes.escrituracion.secuencial;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.caso.CaseStageRepository;
import com.lexia.api.modules.expedientes.caso.LegalCase;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.expedientes.proceso.ProcessStageDefRepository;
import com.lexia.api.modules.expedientes.documentos.ExtractedData;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.EstadoMinutaBorrador;
import com.lexia.api.modules.expedientes.escrituracion.core.MinutaDraft;
import com.lexia.api.modules.expedientes.escrituracion.core.MinutaDraftRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.ObservacionesPorDocumento;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleObservationRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleStudy;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleStudyRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFile;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFileRepository;
import com.lexia.api.modules.expedientes.escrituracion.secuencial.ExpedienteEstadoService;
import com.lexia.api.modules.expedientes.minutas.DatosBiessMinuta;
import com.lexia.api.modules.expedientes.minutas.DatosBiessStore;
import com.lexia.api.modules.expedientes.minutas.MinutaGenerationService;
import com.lexia.api.modules.expedientes.minutas.MinutaViviendaData;
import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore;
import com.lexia.api.modules.identity.AuthorizationService;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class ExpedienteEstadoServiceTest {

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

  @AfterEach
  void clearAuth() {
    AuthContext.clear();
  }

  @Test
  void hidratarLeeBdSinReejecutarLlm() {
    UUID tenant = UUID.randomUUID();
    UUID caseId = UUID.randomUUID();
    UUID writingId = UUID.randomUUID();
    AuthContext.set(
        new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(), tenant, UUID.randomUUID()));

    when(legalCases.findByIdAndTenantIdAndDeletedAtIsNull(caseId, tenant))
        .thenReturn(Optional.of(mock(LegalCase.class)));
    when(documentos.cargar(caseId, tenant)).thenReturn(List.of());
    when(extractedData.findByCaseIdAndTenantIdOrderByFieldLabelAsc(caseId, tenant))
        .thenReturn(
            List.of(ExtractedData.create(tenant, caseId, "comprador.nombres", "ANA", "comprador")));

    WritingFile file = mock(WritingFile.class);
    when(file.getId()).thenReturn(writingId);
    when(writingFiles.findByCaseIdAndTenantIdAndDeletedAtIsNull(caseId, tenant))
        .thenReturn(Optional.of(file));
    when(titleStudies.findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(writingId, tenant))
        .thenReturn(Optional.empty());

    MinutaDraft draft = MinutaDraft.create(tenant, writingId, "VH", "MINUTA_COMPRAVENTA");
    when(minutaDrafts.findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(writingId, tenant))
        .thenReturn(Optional.of(draft));
    MinutaViviendaData minuta = new MinutaViviendaData();
    minuta.setMontoPrestamo("120000");
    when(minutas.leerDatos(draft)).thenReturn(minuta);
    when(datosBiess.cargar(caseId, tenant))
        .thenReturn(new DatosBiessMinuta("120000", "5.99", "240", "ANDRE"));

    ExpedienteEstadoService service =
        new ExpedienteEstadoService(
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
            mock(ObservacionesPorDocumento.class),
            mock(com.lexia.api.modules.notary.NotaryRemisionRepository.class),
            promocionQueResuelve(),
            mock(com.lexia.api.modules.notary.NotaryTenantProfileRepository.class));

    EstadoMinutaBorrador estado = service.hidratar(caseId);

    assertEquals(caseId, estado.caseId());
    assertEquals("120000", estado.datosBiess().monto());
    assertEquals("5.99", estado.datosBiess().tasa());
    assertEquals("ANA", estado.datosExtraidos().comprador().nombres());
    assertTrue(estado.hasDraft());
    assertEquals(draft.getId(), estado.draftId());
    assertEquals("120000", estado.datosMinuta().getMontoPrestamo());
  }

  @Test
  void dictamenConValidacionesLlegaAlEstado() {
    UUID tenant = UUID.randomUUID();
    UUID caseId = UUID.randomUUID();
    UUID writingId = UUID.randomUUID();
    AuthContext.set(
        new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(), tenant, UUID.randomUUID()));

    when(legalCases.findByIdAndTenantIdAndDeletedAtIsNull(caseId, tenant))
        .thenReturn(Optional.of(mock(LegalCase.class)));
    when(documentos.cargar(caseId, tenant)).thenReturn(List.of());
    WritingFile file = mock(WritingFile.class);
    when(file.getId()).thenReturn(writingId);
    when(writingFiles.findByCaseIdAndTenantIdAndDeletedAtIsNull(caseId, tenant))
        .thenReturn(Optional.of(file));
    TitleStudy study = TitleStudy.create(tenant, writingId);
    study.applyResult("WITH_OBSERVATIONS", "Observado");
    study.registrarValidaciones(List.of("Avalúo vigente", "Sin gravámenes"));
    when(titleStudies.findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(writingId, tenant))
        .thenReturn(Optional.of(study));
    when(datosBiess.cargar(caseId, tenant)).thenReturn(new DatosBiessMinuta(null, null, null, null));

    ExpedienteEstadoService service =
        new ExpedienteEstadoService(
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
            mock(ObservacionesPorDocumento.class),
            mock(com.lexia.api.modules.notary.NotaryRemisionRepository.class),
            promocionQueResuelve(),
            mock(com.lexia.api.modules.notary.NotaryTenantProfileRepository.class));

    EstadoMinutaBorrador estado = service.hidratar(caseId);

    assertThat(estado.dictamen().validaciones())
        .containsExactly("Avalúo vigente", "Sin gravámenes");
  }

  @Test
  void wizardStepRetomaEstudioOMinuta() {
    assertEquals(1, ExpedienteEstadoService.wizardStep("e1", 1, false, false, false, false));
    assertEquals(2, ExpedienteEstadoService.wizardStep("e1", 1, false, false, false, true));
    assertEquals(3, ExpedienteEstadoService.wizardStep("e2", 2, false, false, false, true));
    assertEquals(3, ExpedienteEstadoService.wizardStep("e2", 2, false, false, false, false));
    assertEquals(4, ExpedienteEstadoService.wizardStep("e2", 2, false, true, true, true));
    assertEquals(4, ExpedienteEstadoService.wizardStep("e1", 1, false, false, true, false));
    assertEquals(5, ExpedienteEstadoService.wizardStep("e4", 4, true, true, true, true));
  }

  /** Promoción mock: los ids que llegan ya son oficiales (sin borrador). */
  private static com.lexia.api.modules.expedientes.caso.BorradorPromocionService promocionQueResuelve() {
    var promocion = mock(com.lexia.api.modules.expedientes.caso.BorradorPromocionService.class);
    org.mockito.Mockito.lenient().when(promocion.expedienteOficial(any()))
        .thenAnswer(inv -> java.util.Optional.of(inv.getArgument(0)));
    return promocion;
  }
}
