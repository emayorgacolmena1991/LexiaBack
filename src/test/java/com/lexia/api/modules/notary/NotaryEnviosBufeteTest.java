package com.lexia.api.modules.notary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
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
import com.lexia.api.modules.identity.AuditEventRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.identity.MembershipRepository;
import com.lexia.api.modules.notifications.BrevoProperties;
import com.lexia.api.modules.notifications.EmailNotificationService;
import com.lexia.api.modules.tenancy.TenantRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;

/** Bandeja de envíos del bufete: solo sus remisiones, filtro por estado y paginación acotada. */
class NotaryEnviosBufeteTest {

  private static final UUID FIRMA = UUID.randomUUID();
  private static final UUID OTRA_FIRMA = UUID.randomUUID();
  private static final UUID NOTARIA = UUID.randomUUID();
  private static final UUID USUARIO = UUID.randomUUID();
  private static final String ENVIADO = "ENVIADO_A_NOTARIA";

  private final AuthorizationService authorization = mock(AuthorizationService.class);
  private final NotaryRemisionRepository remisiones = mock(NotaryRemisionRepository.class);
  private final NotaryRemisionVersionRepository versiones = mock(NotaryRemisionVersionRepository.class);
  private final NotaryTenantProfileRepository perfiles = mock(NotaryTenantProfileRepository.class);
  private NotaryCrossTenantService service;

  @BeforeEach
  void setUp() {
    service =
        new NotaryCrossTenantService(
            authorization,
            mock(TenantRepository.class),
            perfiles,
            mock(TenantNotaryPartnershipRepository.class),
            mock(NotaryFirmAssignmentRepository.class),
            remisiones,
            mock(NotaryRemisionDocumentRepository.class),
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
            mock(NotaryEscrituraRepository.class),
            new ObjectMapper(),
            mock(MembershipRepository.class),
            mock(CaseCycleMetricsService.class));
    NotaryTenantProfile perfil = mock(NotaryTenantProfile.class);
    when(perfil.getTenantId()).thenReturn(NOTARIA);
    when(perfil.getOfficialName()).thenReturn("Notaría 21");
    when(perfiles.findAllById(any())).thenReturn(List.of(perfil));
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  @Test
  void listaSoloLasRemisionesDelBufeteDeLaSesion() {
    comoBufete(FIRMA);
    NotaryRemision propia = remision(FIRMA);
    when(remisiones.findByFirmTenantId(eq(FIRMA), any())).thenReturn(pagina(propia));
    NotaryRemisionVersionRepository.VersionVigente vigente = version(propia.getId(), 3);
    when(versiones.versionesVigentes(any())).thenReturn(List.of(vigente));

    NotaryDtos.EnviosBufetePage resultado = service.enviosDelBufete(null, 0, 20);

    assertEquals(1, resultado.items().size());
    NotaryDtos.EnvioBufeteDto fila = resultado.items().get(0);
    assertEquals(propia.getId(), fila.id());
    assertEquals("Notaría 21", fila.notariaNombre());
    assertEquals(3, fila.versionVigente());
    assertEquals(1, resultado.total());
  }

  @Test
  void otroBufeteSoloConsultaSusPropiasRemisiones() {
    comoBufete(OTRA_FIRMA);
    when(remisiones.findByFirmTenantId(eq(OTRA_FIRMA), any())).thenReturn(pagina());

    NotaryDtos.EnviosBufetePage resultado = service.enviosDelBufete(null, 0, 20);

    assertEquals(0, resultado.items().size());
    verify(remisiones, never()).findByFirmTenantId(eq(FIRMA), any());
  }

  @Test
  void filtraPorEstadoNormalizado() {
    comoBufete(FIRMA);
    when(remisiones.findByFirmTenantIdAndEstado(eq(FIRMA), eq(ENVIADO), any())).thenReturn(pagina());

    service.enviosDelBufete(" enviado_a_notaria ", 0, 20);

    verify(remisiones).findByFirmTenantIdAndEstado(eq(FIRMA), eq(ENVIADO), any());
    verify(remisiones, never()).findByFirmTenantId(any(), any());
  }

  @Test
  void estadoInvalidoDaBadRequestSinConsultar() {
    comoBufete(FIRMA);

    ApiException error =
        assertThrows(ApiException.class, () -> service.enviosDelBufete("INVENTADO", 0, 20));

    assertEquals(HttpStatus.BAD_REQUEST, error.getStatus());
    verify(remisiones, never()).findByFirmTenantIdAndEstado(any(), anyString(), any());
  }

  @Test
  void tamanoSeAcotaA100YLaOrdenEsPorEmisionDescendente() {
    comoBufete(FIRMA);
    when(remisiones.findByFirmTenantId(eq(FIRMA), any())).thenReturn(pagina());

    service.enviosDelBufete(null, -4, 500);

    ArgumentCaptor<Pageable> captor = ArgumentCaptor.forClass(Pageable.class);
    verify(remisiones).findByFirmTenantId(eq(FIRMA), captor.capture());
    assertEquals(0, captor.getValue().getPageNumber());
    assertEquals(100, captor.getValue().getPageSize());
    assertEquals(Sort.Direction.DESC, captor.getValue().getSort().getOrderFor("emitidoEn").getDirection());
  }

  @Test
  void sinLecturaDelBufeteNoSeConsulta() {
    comoBufete(FIRMA);
    doThrow(new ApiException(HttpStatus.FORBIDDEN, "NO_PERMISO", "Sin permiso."))
        .when(authorization)
        .requirePermission("escrituracion:notaria:enviar");

    assertThrows(ApiException.class, () -> service.enviosDelBufete(null, 0, 20));
    verify(remisiones, never()).findByFirmTenantId(any(), any());
  }

  private static NotaryRemision remision(UUID firma) {
    NotaryRemision r = mock(NotaryRemision.class);
    when(r.getId()).thenReturn(UUID.randomUUID());
    when(r.getFirmTenantId()).thenReturn(firma);
    when(r.getNotaryTenantId()).thenReturn(NOTARIA);
    when(r.getExpedienteCodigo()).thenReturn("LEX-2026-001");
    when(r.getFirmLegalCaseId()).thenReturn(UUID.randomUUID());
    when(r.getEstado()).thenReturn(ENVIADO);
    when(r.getEmitidoEn()).thenReturn(Instant.parse("2026-12-01T10:00:00Z"));
    return r;
  }

  private static NotaryRemisionVersionRepository.VersionVigente version(UUID remisionId, int numero) {
    NotaryRemisionVersionRepository.VersionVigente v =
        mock(NotaryRemisionVersionRepository.VersionVigente.class);
    when(v.getRemisionId()).thenReturn(remisionId);
    when(v.getVersionNo()).thenReturn(numero);
    return v;
  }

  private static Page<NotaryRemision> pagina(NotaryRemision... filas) {
    return new PageImpl<>(List.of(filas));
  }

  private void comoBufete(UUID firma) {
    AuthContext.set(new AuthPrincipal(USUARIO, UUID.randomUUID(), firma, UUID.randomUUID()));
  }
}
