package com.lexia.api.modules.notary;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.expedientes.documentos.DocumentVersionRepository;
import com.lexia.api.modules.expedientes.documentos.ExpedienteDocumentoStorage;
import com.lexia.api.modules.expedientes.documentos.LegalDocumentRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.MinutaDraftRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleStudyRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFileRepository;
import com.lexia.api.modules.expedientes.minutas.DocxMinutaRenderer;
import com.lexia.api.modules.expedientes.minutas.DocxPdfConverter;
import com.lexia.api.modules.expedientes.minutas.MinutaGenerationService;
import com.lexia.api.modules.expedientes.minutas.MinutaTemplateCatalog;
import com.lexia.api.modules.identity.AppUserRepository;
import com.lexia.api.modules.identity.AuditEventRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.notifications.BrevoProperties;
import com.lexia.api.modules.notifications.EmailNotificationService;
import com.lexia.api.modules.tenancy.TenantRepository;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/**
 * Aislamiento entre tenants en el vínculo bufete-notaría. Sin BD: los repositorios simulan el
 * filtro por tenant. Todo acceso ajeno debe responder 404, sin revelar que el recurso existe.
 */
class NotaryCrossTenantAislamientoTest {

  private static final UUID BUFETE_A = UUID.randomUUID();
  private static final UUID BUFETE_B = UUID.randomUUID();
  private static final UUID NOTARIA_X = UUID.randomUUID();
  private static final UUID NOTARIA_Y = UUID.randomUUID();
  private static final UUID NOTARIA_N1 = UUID.randomUUID();
  private static final UUID NOTARIA_N2 = UUID.randomUUID();
  private static final UUID NOTARIA_N3 = UUID.randomUUID();

  private final AuthorizationService authorization = mock(AuthorizationService.class);
  private final TenantNotaryPartnershipRepository vinculosRepo =
      mock(TenantNotaryPartnershipRepository.class);
  private final NotaryFirmAssignmentRepository asignaciones =
      mock(NotaryFirmAssignmentRepository.class);
  private final NotaryTenantProfileRepository perfiles = mock(NotaryTenantProfileRepository.class);
  private final NotaryRemisionRepository remisiones = mock(NotaryRemisionRepository.class);
  private final NotaryRemisionDocumentRepository documentos =
      mock(NotaryRemisionDocumentRepository.class);
  private final NotaryRemisionVersionRepository versiones =
      mock(NotaryRemisionVersionRepository.class);
  private final NotaryEscrituraRepository escrituras = mock(NotaryEscrituraRepository.class);
  private final Map<String, TenantNotaryPartnership> vinculosPorPareja = new HashMap<>();
  private NotaryCrossTenantService service;
  private NotaryEscrituraService escrituraService;

  @BeforeEach
  void setUp() {
    when(vinculosRepo.findByFirmTenantIdAndNotaryTenantId(any(), any()))
        .thenAnswer(
            llamada ->
                Optional.ofNullable(
                    vinculosPorPareja.get(
                        llamada.getArgument(0) + "|" + llamada.getArgument(1))));

    service =
        new NotaryCrossTenantService(
            authorization,
            mock(TenantRepository.class),
            perfiles,
            vinculosRepo,
            asignaciones,
            remisiones,
            documentos,
            versiones,
            mock(TitleStudyRepository.class),
            mock(MinutaDraftRepository.class),
            mock(MinutaGenerationService.class),
            mock(LegalCaseRepository.class),
            mock(WritingFileRepository.class),
            mock(LegalDocumentRepository.class),
            mock(DocumentVersionRepository.class),
            mock(ExpedienteDocumentoStorage.class),
            mock(AuditEventRepository.class),
            mock(EmailNotificationService.class),
            mock(AppUserRepository.class),
            mock(BrevoProperties.class),
            escrituras,
            new ObjectMapper(),
            mock(com.lexia.api.modules.identity.MembershipRepository.class),
            mock(com.lexia.api.modules.expedientes.metricas.CaseCycleMetricsService.class));

    escrituraService =
        new NotaryEscrituraService(
            authorization,
            remisiones,
            versiones,
            escrituras,
            mock(NotaryEscrituraCompartidaRepository.class),
            perfiles,
            mock(NotaryLogoService.class),
            mock(DocxMinutaRenderer.class),
            mock(DocxPdfConverter.class),
            mock(MinutaTemplateCatalog.class),
            mock(ExpedienteDocumentoStorage.class),
            mock(AppUserRepository.class),
            mock(AuditEventRepository.class),
            new ObjectMapper());
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  @Test
  void catalogoSoloMuestraVinculosDelBufeteDeLaSesion() {
    vincular(BUFETE_B, NOTARIA_N1, "ACTIVE");
    vincular(BUFETE_A, NOTARIA_N2, "PENDING");
    vincular(BUFETE_A, NOTARIA_N3, "ACTIVE");
    NotaryTenantProfile p1 = perfil(NOTARIA_N1);
    NotaryTenantProfile p2 = perfil(NOTARIA_N2);
    NotaryTenantProfile p3 = perfil(NOTARIA_N3);
    when(perfiles.findByListedTrueOrderByCantonAscOfficialNameAsc()).thenReturn(List.of(p1, p2, p3));
    sesion(BUFETE_A);

    List<NotaryDtos.NotaryCatalogItemDto> catalogo = service.catalogForFirm();

    assertThat(estadoEn(catalogo, NOTARIA_N1)).isEqualTo("NONE");
    assertThat(estadoEn(catalogo, NOTARIA_N2)).isEqualTo("PENDING");
    assertThat(estadoEn(catalogo, NOTARIA_N3)).isEqualTo("ACTIVE");
  }

  @Test
  void bufeteAjenoNoLeeNiEditaRemisionDeOtroBufete() {
    NotaryRemision remisionDeB = remision(UUID.randomUUID(), BUFETE_B, NOTARIA_N1);
    when(remisiones.findById(remisionDeB.getId())).thenReturn(Optional.of(remisionDeB));
    sesion(BUFETE_A);
    UUID documento = UUID.randomUUID();

    assertNotFound(() -> service.getRemision(remisionDeB.getId()));
    assertNotFound(() -> service.readRemisionDocument(remisionDeB.getId(), documento));
    assertNotFound(
        () -> service.editarRemision(remisionDeB.getId(), new NotaryDtos.CrearVersionBody("x")));
  }

  @Test
  void notariaAjenaNoLeeRemisionDirigidaAOtraNotaria() {
    NotaryRemision remisionParaY = remision(UUID.randomUUID(), BUFETE_A, NOTARIA_Y);
    when(remisiones.findById(remisionParaY.getId())).thenReturn(Optional.of(remisionParaY));
    sesion(NOTARIA_X);
    UUID documento = UUID.randomUUID();
    UUID escritura = UUID.randomUUID();

    assertNotFound(() -> service.getRemision(remisionParaY.getId()));
    assertNotFound(() -> service.readRemisionDocument(remisionParaY.getId(), documento));
    assertNotFound(() -> escrituraService.archivo(remisionParaY.getId(), escritura));
  }

  @Test
  void notariaAjenaNoAceptaNiRechazaVinculoDeOtraNotaria() {
    UUID vinculo = UUID.randomUUID();
    TenantNotaryPartnership deY = mock(TenantNotaryPartnership.class);
    when(deY.getNotaryTenantId()).thenReturn(NOTARIA_Y);
    when(vinculosRepo.findById(vinculo)).thenReturn(Optional.of(deY));
    sesion(NOTARIA_X);

    assertNotFound(() -> service.approvePartnership(vinculo));
    verify(vinculosRepo, never()).save(any());
  }

  @Test
  void documentoDeOtraRemisionConRemisionPropiaDaNotFound() {
    UUID remisionPropia = UUID.randomUUID();
    UUID documentoAjeno = UUID.randomUUID();
    NotaryRemision propia = remision(remisionPropia, BUFETE_A, NOTARIA_N1);
    when(remisiones.findById(remisionPropia)).thenReturn(Optional.of(propia));
    when(documentos.findByRemisionIdAndId(remisionPropia, documentoAjeno)).thenReturn(Optional.empty());
    sesion(BUFETE_A);

    assertNotFound(() -> service.readRemisionDocument(remisionPropia, documentoAjeno));
    verify(documentos, never()).findById(documentoAjeno);
  }

  private void vincular(UUID bufete, UUID notaria, String estado) {
    TenantNotaryPartnership vinculo = mock(TenantNotaryPartnership.class);
    when(vinculo.getStatus()).thenReturn(estado);
    vinculosPorPareja.put(bufete + "|" + notaria, vinculo);
  }

  private static NotaryTenantProfile perfil(UUID tenantId) {
    NotaryTenantProfile perfil = mock(NotaryTenantProfile.class);
    when(perfil.getTenantId()).thenReturn(tenantId);
    return perfil;
  }

  private static NotaryRemision remision(UUID id, UUID firma, UUID notaria) {
    NotaryRemision remision = mock(NotaryRemision.class);
    when(remision.getId()).thenReturn(id);
    when(remision.getFirmTenantId()).thenReturn(firma);
    when(remision.getNotaryTenantId()).thenReturn(notaria);
    return remision;
  }

  private static String estadoEn(List<NotaryDtos.NotaryCatalogItemDto> catalogo, UUID notaria) {
    return catalogo.stream()
        .filter(item -> item.notaryTenantId().equals(notaria))
        .findFirst()
        .orElseThrow()
        .partnershipStatus();
  }

  private static void sesion(UUID tenant) {
    AuthContext.set(new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(), tenant, UUID.randomUUID()));
  }

  private static void assertNotFound(Runnable accion) {
    ApiException ex = assertThrows(ApiException.class, accion::run);
    assertThat(ex.getStatus()).isEqualTo(HttpStatus.NOT_FOUND);
  }
}
