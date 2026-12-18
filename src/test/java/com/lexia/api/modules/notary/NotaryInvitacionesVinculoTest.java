package com.lexia.api.modules.notary;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import com.lexia.api.modules.expedientes.metricas.CaseCycleMetricsService;
import com.lexia.api.modules.expedientes.minutas.MinutaGenerationService;
import com.lexia.api.modules.identity.AppUserRepository;
import com.lexia.api.modules.identity.AuditEvent;
import com.lexia.api.modules.identity.AuditEventRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.identity.MembershipRepository;
import com.lexia.api.modules.notifications.BrevoProperties;
import com.lexia.api.modules.notifications.EmailNotificationService;
import com.lexia.api.modules.tenancy.Tenant;
import com.lexia.api.modules.tenancy.TenantRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;

/** Invitaciones del vínculo en los dos sentidos: notaría → bufete y bufete → notaría. */
class NotaryInvitacionesVinculoTest {

  private static final UUID FIRMA = UUID.randomUUID();
  private static final UUID OTRA_FIRMA = UUID.randomUUID();
  private static final UUID NOTARIA = UUID.randomUUID();
  private static final UUID OTRA_NOTARIA = UUID.randomUUID();
  private static final UUID USUARIO = UUID.randomUUID();

  private final TenantNotaryPartnershipRepository vinculos =
      mock(TenantNotaryPartnershipRepository.class);
  private final NotaryTenantProfileRepository perfiles = mock(NotaryTenantProfileRepository.class);
  private final TenantRepository tenants = mock(TenantRepository.class);
  private final AuditEventRepository auditoria = mock(AuditEventRepository.class);
  private NotaryCrossTenantService service;

  @BeforeEach
  void setUp() {
    NotaryTenantProfile perfil = mock(NotaryTenantProfile.class);
    when(perfil.getOfficialName()).thenReturn("Notaría 21");
    when(perfil.getContactEmail()).thenReturn("notaria@example.com");
    when(perfiles.findById(NOTARIA)).thenReturn(Optional.of(perfil));
    when(perfiles.findById(OTRA_NOTARIA)).thenReturn(Optional.of(perfil));
    Tenant firma = tenant(FIRMA, "bufete-uno", "LEGAL_FIRM");
    Tenant notaria = tenant(NOTARIA, "notaria-gye-21", "NOTARY");
    Tenant otraFirma = tenant(OTRA_FIRMA, "bufete-dos", "LEGAL_FIRM");
    when(tenants.findById(FIRMA)).thenReturn(Optional.of(firma));
    when(tenants.findById(OTRA_FIRMA)).thenReturn(Optional.of(otraFirma));
    when(tenants.findById(NOTARIA)).thenReturn(Optional.of(notaria));
    when(tenants.findByCode("bufete-uno")).thenReturn(Optional.of(firma));
    when(tenants.findByCode("bufete-dos")).thenReturn(Optional.of(otraFirma));
    when(tenants.findByCode("notaria-gye-21")).thenReturn(Optional.of(notaria));
    when(vinculos.save(any())).thenAnswer(llamada -> llamada.getArgument(0));

    service =
        new NotaryCrossTenantService(
            mock(AuthorizationService.class),
            tenants,
            perfiles,
            vinculos,
            mock(NotaryFirmAssignmentRepository.class),
            mock(NotaryRemisionRepository.class),
            mock(NotaryRemisionDocumentRepository.class),
            mock(NotaryRemisionVersionRepository.class),
            mock(TitleStudyRepository.class),
            mock(MinutaDraftRepository.class),
            mock(MinutaGenerationService.class),
            mock(LegalCaseRepository.class),
            mock(WritingFileRepository.class),
            mock(LegalDocumentRepository.class),
            mock(DocumentVersionRepository.class),
            mock(ExpedienteDocumentoStorage.class),
            auditoria,
            mock(EmailNotificationService.class),
            mock(AppUserRepository.class),
            mock(BrevoProperties.class),
            mock(NotaryEscrituraRepository.class),
            new ObjectMapper(),
            mock(MembershipRepository.class),
            mock(CaseCycleMetricsService.class));
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  // --- Notaría invita a bufete ---

  @Test
  void invitarSinVinculoCreaPendienteIniciadoPorLaNotaria() {
    comoNotaria();
    when(vinculos.findByFirmTenantIdAndNotaryTenantId(FIRMA, NOTARIA)).thenReturn(Optional.empty());

    NotaryDtos.PartnershipDto dto = service.invitarBufete(invitacion("bufete-uno"));

    assertEquals("PENDING", dto.status());
    ArgumentCaptor<TenantNotaryPartnership> guardado = capturarGuardado();
    assertEquals(NOTARIA, guardado.getValue().getInitiatedByTenantId());
    assertEquals("NOTARY_PARTNERSHIP_INVITED", ultimoEvento());
  }

  @Test
  void invitarTrasRechazoReabreComoPendienteDeLaNotaria() {
    comoNotaria();
    TenantNotaryPartnership rechazado = solicitudDelBufete();
    rechazado.reject();
    when(vinculos.findByFirmTenantIdAndNotaryTenantId(FIRMA, NOTARIA))
        .thenReturn(Optional.of(rechazado));

    NotaryDtos.PartnershipDto dto = service.invitarBufete(invitacion("bufete-uno"));

    assertEquals("PENDING", dto.status());
    assertEquals(NOTARIA, rechazado.getInitiatedByTenantId());
    assertEquals("NOTARY_PARTNERSHIP_INVITED", ultimoEvento());
  }

  @Test
  void invitarCuandoElBufeteYaSolicitoAceptaElVinculo() {
    comoNotaria();
    TenantNotaryPartnership solicitud = solicitudDelBufete();
    when(vinculos.findByFirmTenantIdAndNotaryTenantId(FIRMA, NOTARIA))
        .thenReturn(Optional.of(solicitud));

    NotaryDtos.PartnershipDto dto = service.invitarBufete(invitacion("bufete-uno"));

    assertEquals("ACTIVE", dto.status());
    assertEquals("NOTARY_PARTNERSHIP_APPROVED", ultimoEvento());
  }

  @Test
  void invitarSiYaHayInvitacionPendienteDaConflicto() {
    comoNotaria();
    TenantNotaryPartnership enviada = invitacionDeLaNotaria();
    when(vinculos.findByFirmTenantIdAndNotaryTenantId(FIRMA, NOTARIA))
        .thenReturn(Optional.of(enviada));

    assertStatus(HttpStatus.CONFLICT, () -> service.invitarBufete(invitacion("bufete-uno")));
    verify(vinculos, never()).save(any());
  }

  @Test
  void invitarSobreVinculoActivoDaConflicto() {
    comoNotaria();
    TenantNotaryPartnership activo = solicitudDelBufete();
    activo.approve();
    when(vinculos.findByFirmTenantIdAndNotaryTenantId(FIRMA, NOTARIA))
        .thenReturn(Optional.of(activo));

    assertStatus(HttpStatus.CONFLICT, () -> service.invitarBufete(invitacion("bufete-uno")));
    verify(vinculos, never()).save(any());
  }

  @Test
  void invitarSobreVinculoSuspendidoDaConflicto() {
    comoNotaria();
    TenantNotaryPartnership suspendido = solicitudDelBufete();
    suspendido.approve();
    suspendido.suspend();
    when(vinculos.findByFirmTenantIdAndNotaryTenantId(FIRMA, NOTARIA))
        .thenReturn(Optional.of(suspendido));

    assertStatus(HttpStatus.CONFLICT, () -> service.invitarBufete(invitacion("bufete-uno")));
    verify(vinculos, never()).save(any());
  }

  @Test
  void invitarANoBufeteOInexistenteDaNotFound() {
    comoNotaria();

    assertStatus(HttpStatus.NOT_FOUND, () -> service.invitarBufete(invitacion("notaria-gye-21")));
    assertStatus(HttpStatus.NOT_FOUND, () -> service.invitarBufete(invitacion("no-existe")));
    verify(vinculos, never()).save(any());
  }

  @Test
  void invitarPorRucDaBadRequestPorqueLosBufetesNoTienenRuc() {
    comoNotaria();

    assertStatus(
        HttpStatus.BAD_REQUEST,
        () -> service.invitarBufete(new NotaryDtos.InvitarBufeteBody("1790000000001", null)));
    verify(vinculos, never()).save(any());
  }

  // --- Bufete responde invitaciones ---

  @Test
  void bufeteVeSoloInvitacionesDeNotariasNoLasSuyas() {
    comoBufete();
    TenantNotaryPartnership recibida = invitacionDeLaNotaria();
    TenantNotaryPartnership solicitud = solicitudDelBufete();
    when(vinculos.findByFirmTenantIdAndStatus(FIRMA, "PENDING"))
        .thenReturn(List.of(recibida, solicitud));

    List<NotaryDtos.PartnershipDto> lista = service.invitacionesRecibidas();

    assertEquals(1, lista.size());
    assertEquals(recibida.getId(), lista.get(0).id());
  }

  @Test
  void aceptarInvitacionDeLaNotariaLaDejaActiva() {
    comoBufete();
    TenantNotaryPartnership invitacion = invitacionDeLaNotaria();
    when(vinculos.findById(invitacion.getId())).thenReturn(Optional.of(invitacion));

    NotaryDtos.PartnershipDto dto = service.aceptarInvitacion(invitacion.getId());

    assertEquals("ACTIVE", dto.status());
    verify(vinculos).save(invitacion);
    assertEquals("NOTARY_PARTNERSHIP_APPROVED", ultimoEvento());
  }

  @Test
  void rechazarInvitacionDeLaNotariaLaDejaRechazada() {
    comoBufete();
    TenantNotaryPartnership invitacion = invitacionDeLaNotaria();
    when(vinculos.findById(invitacion.getId())).thenReturn(Optional.of(invitacion));

    NotaryDtos.PartnershipDto dto = service.rechazarInvitacion(invitacion.getId());

    assertEquals("REJECTED", dto.status());
    assertEquals("NOTARY_PARTNERSHIP_REJECTED", ultimoEvento());
  }

  @Test
  void bufeteAjenoNoVeNiActuaSobreLaInvitacion() {
    comoBufete();
    TenantNotaryPartnership deOtro = TenantNotaryPartnership.iniciar(OTRA_FIRMA, NOTARIA, "x@x.ec", NOTARIA);
    when(vinculos.findById(deOtro.getId())).thenReturn(Optional.of(deOtro));

    assertStatus(HttpStatus.NOT_FOUND, () -> service.aceptarInvitacion(deOtro.getId()));
    assertStatus(HttpStatus.NOT_FOUND, () -> service.rechazarInvitacion(deOtro.getId()));
    verify(vinculos, never()).save(any());
  }

  @Test
  void bufeteNoPuedeAceptarSuPropiaSolicitud() {
    comoBufete();
    TenantNotaryPartnership solicitud = solicitudDelBufete();
    when(vinculos.findById(solicitud.getId())).thenReturn(Optional.of(solicitud));

    assertStatus(HttpStatus.CONFLICT, () -> service.aceptarInvitacion(solicitud.getId()));
    assertStatus(HttpStatus.CONFLICT, () -> service.rechazarInvitacion(solicitud.getId()));
    verify(vinculos, never()).save(any());
  }

  @Test
  void responderUnaInvitacionYaRespondidaDaConflicto() {
    comoBufete();
    TenantNotaryPartnership invitacion = invitacionDeLaNotaria();
    invitacion.reject();
    when(vinculos.findById(invitacion.getId())).thenReturn(Optional.of(invitacion));

    assertStatus(HttpStatus.CONFLICT, () -> service.aceptarInvitacion(invitacion.getId()));
    verify(vinculos, never()).save(any());
  }

  @Test
  void solicitudDelBufeteSobreInvitacionDeLaNotariaLaActiva() {
    comoBufete();
    TenantNotaryPartnership invitacion = invitacionDeLaNotaria();
    when(vinculos.findByFirmTenantIdAndNotaryTenantId(FIRMA, NOTARIA))
        .thenReturn(Optional.of(invitacion));

    NotaryDtos.PartnershipDto dto =
        service.requestPartnership(new NotaryDtos.RequestPartnershipBody("notaria-gye-21", null));

    assertEquals("ACTIVE", dto.status());
    assertEquals("NOTARY_PARTNERSHIP_APPROVED", ultimoEvento());
  }

  // --- Coherencia con el flujo existente ---

  @Test
  void notariaNoApruebaNiRechazaSuPropiaInvitacion() {
    comoNotaria();
    TenantNotaryPartnership invitacion = invitacionDeLaNotaria();
    when(vinculos.findById(invitacion.getId())).thenReturn(Optional.of(invitacion));

    assertStatus(HttpStatus.CONFLICT, () -> service.approvePartnership(invitacion.getId()));
    assertStatus(HttpStatus.CONFLICT, () -> service.rechazarPartnership(invitacion.getId()));
    verify(vinculos, never()).save(any());
  }

  @Test
  void notariaApruebaSolicitudDelBufete() {
    comoNotaria();
    TenantNotaryPartnership solicitud = solicitudDelBufete();
    when(vinculos.findById(solicitud.getId())).thenReturn(Optional.of(solicitud));

    assertEquals("ACTIVE", service.approvePartnership(solicitud.getId()).status());
  }

  @Test
  void bandejaDeLaNotariaSoloTraeSolicitudesDelBufete() {
    comoNotaria();
    TenantNotaryPartnership solicitud = solicitudDelBufete();
    TenantNotaryPartnership invitacion = invitacionDeLaNotaria();
    when(vinculos.findByNotaryTenantIdAndStatus(NOTARIA, "PENDING"))
        .thenReturn(List.of(solicitud, invitacion));

    List<NotaryDtos.PartnershipDto> lista = service.pendingPartnershipsForNotary();

    assertEquals(1, lista.size());
    assertEquals(solicitud.getId(), lista.get(0).id());
  }

  @Test
  void invitacionesEnviadasYVinculadosSeFiltranPorEstadoEIniciador() {
    comoNotaria();
    TenantNotaryPartnership enviada = invitacionDeLaNotaria();
    TenantNotaryPartnership activo = solicitudDelBufete();
    activo.approve();
    when(vinculos.findByNotaryTenantIdAndStatus(NOTARIA, "PENDING")).thenReturn(List.of(enviada));
    when(vinculos.findByNotaryTenantIdAndStatus(NOTARIA, "ACTIVE")).thenReturn(List.of(activo));

    assertEquals(enviada.getId(), service.invitacionesEnviadas().get(0).id());
    assertEquals(activo.getId(), service.vinculados().get(0).id());
  }

  // --- Helpers ---

  private static Tenant tenant(UUID id, String code, String kind) {
    Tenant t = mock(Tenant.class);
    when(t.getId()).thenReturn(id);
    when(t.getCode()).thenReturn(code);
    when(t.getName()).thenReturn(code);
    when(t.getTenantKind()).thenReturn(kind);
    return t;
  }

  private static TenantNotaryPartnership solicitudDelBufete() {
    return TenantNotaryPartnership.request(FIRMA, NOTARIA, "notaria@example.com");
  }

  private static TenantNotaryPartnership invitacionDeLaNotaria() {
    return TenantNotaryPartnership.iniciar(FIRMA, NOTARIA, "notaria@example.com", NOTARIA);
  }

  private static NotaryDtos.InvitarBufeteBody invitacion(String codigo) {
    return new NotaryDtos.InvitarBufeteBody(null, codigo);
  }

  private void comoNotaria() {
    AuthContext.set(new AuthPrincipal(USUARIO, UUID.randomUUID(), NOTARIA, UUID.randomUUID()));
  }

  private void comoBufete() {
    AuthContext.set(new AuthPrincipal(USUARIO, UUID.randomUUID(), FIRMA, UUID.randomUUID()));
  }

  @SuppressWarnings("unchecked")
  private ArgumentCaptor<TenantNotaryPartnership> capturarGuardado() {
    ArgumentCaptor<TenantNotaryPartnership> captor = ArgumentCaptor.forClass(TenantNotaryPartnership.class);
    verify(vinculos, Mockito.atLeastOnce()).save(captor.capture());
    return captor;
  }

  private String ultimoEvento() {
    ArgumentCaptor<AuditEvent> captor = ArgumentCaptor.forClass(AuditEvent.class);
    verify(auditoria, Mockito.atLeastOnce()).save(captor.capture());
    return captor.getValue().getEvent();
  }

  private static void assertStatus(HttpStatus esperado, Executable accion) {
    ApiException error = assertThrows(ApiException.class, accion);
    assertEquals(esperado, error.getStatus());
  }
}
