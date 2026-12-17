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
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

/** Estados del vínculo bufete–notaría: rechazo, aprobación y re-solicitud. */
class NotaryVinculoEstadosTest {

  private static final UUID FIRMA = UUID.randomUUID();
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
    comoNotaria();
    NotaryTenantProfile perfil = mock(NotaryTenantProfile.class);
    when(perfil.getOfficialName()).thenReturn("Notaría 21");
    when(perfil.getContactEmail()).thenReturn("notaria@example.com");
    when(perfiles.findById(any())).thenReturn(Optional.of(perfil));
    Tenant notaria = mock(Tenant.class);
    when(notaria.getId()).thenReturn(NOTARIA);
    when(notaria.getTenantKind()).thenReturn(TenantKind.NOTARY.name());
    when(tenants.findById(NOTARIA)).thenReturn(Optional.of(notaria));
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

  @Test
  void rechazarPasaUnVinculoPendienteAREchazadoYAudita() {
    TenantNotaryPartnership vinculo = pendiente();
    when(vinculos.findById(vinculo.getId())).thenReturn(Optional.of(vinculo));

    NotaryDtos.PartnershipDto dto = service.rechazarPartnership(vinculo.getId());

    assertEquals("REJECTED", dto.status());
    verify(vinculos).save(vinculo);
    assertEquals("NOTARY_PARTNERSHIP_REJECTED", ultimoEvento());
  }

  @Test
  void rechazarUnVinculoDeOtraNotariaDaNotFound() {
    TenantNotaryPartnership ajeno = TenantNotaryPartnership.request(FIRMA, OTRA_NOTARIA, "x@x.ec");
    when(vinculos.findById(ajeno.getId())).thenReturn(Optional.of(ajeno));

    assertStatus(HttpStatus.NOT_FOUND, () -> service.rechazarPartnership(ajeno.getId()));
    verify(vinculos, never()).save(any());
  }

  @Test
  void rechazarSoloDesdePendienteDaConflicto() {
    TenantNotaryPartnership activo = pendiente();
    activo.approve();
    when(vinculos.findById(activo.getId())).thenReturn(Optional.of(activo));

    assertStatus(HttpStatus.CONFLICT, () -> service.rechazarPartnership(activo.getId()));
    verify(vinculos, never()).save(any());
  }

  @Test
  void aprobarFueraDePendienteDaConflicto() {
    TenantNotaryPartnership rechazado = pendiente();
    rechazado.reject();
    when(vinculos.findById(rechazado.getId())).thenReturn(Optional.of(rechazado));

    assertStatus(HttpStatus.CONFLICT, () -> service.approvePartnership(rechazado.getId()));
    verify(vinculos, never()).save(any());
  }

  @Test
  void resolicitarUnRechazadoLoReabreComoPendiente() {
    TenantNotaryPartnership rechazado = pendiente();
    rechazado.reject();
    when(vinculos.findByFirmTenantIdAndNotaryTenantId(FIRMA, NOTARIA))
        .thenReturn(Optional.of(rechazado));
    comoBufete();

    NotaryDtos.PartnershipDto dto = service.requestPartnership(solicitud());

    assertEquals("PENDING", dto.status());
    verify(vinculos).save(rechazado);
    assertEquals("NOTARY_PARTNERSHIP_REQUESTED", ultimoEvento());
  }

  @Test
  void resolicitarUnSuspendidoDaConflictoConMotivo() {
    TenantNotaryPartnership suspendido = pendiente();
    suspendido.approve();
    suspendido.suspend();
    when(vinculos.findByFirmTenantIdAndNotaryTenantId(FIRMA, NOTARIA))
        .thenReturn(Optional.of(suspendido));
    comoBufete();

    ApiException error =
        assertThrows(ApiException.class, () -> service.requestPartnership(solicitud()));

    assertEquals(HttpStatus.CONFLICT, error.getStatus());
    assertEquals("El vínculo está suspendido por la notaría.", error.getMessage());
    verify(vinculos, never()).save(any());
  }

  private static TenantNotaryPartnership pendiente() {
    return TenantNotaryPartnership.request(FIRMA, NOTARIA, "notaria@example.com");
  }

  private static NotaryDtos.RequestPartnershipBody solicitud() {
    return new NotaryDtos.RequestPartnershipBody("notaria-gye-21", null);
  }

  private void comoNotaria() {
    AuthContext.set(new AuthPrincipal(USUARIO, UUID.randomUUID(), NOTARIA, UUID.randomUUID()));
  }

  private void comoBufete() {
    AuthContext.set(new AuthPrincipal(USUARIO, UUID.randomUUID(), FIRMA, UUID.randomUUID()));
  }

  private String ultimoEvento() {
    ArgumentCaptor<AuditEvent> captor = ArgumentCaptor.forClass(AuditEvent.class);
    verify(auditoria, org.mockito.Mockito.atLeastOnce()).save(captor.capture());
    return captor.getValue().getEvent();
  }

  private static void assertStatus(HttpStatus esperado, Executable accion) {
    ApiException error = assertThrows(ApiException.class, accion);
    assertEquals(esperado, error.getStatus());
  }
}
