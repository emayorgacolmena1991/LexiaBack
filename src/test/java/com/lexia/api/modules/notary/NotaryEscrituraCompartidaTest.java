package com.lexia.api.modules.notary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.documentos.ExpedienteDocumentoStorage;
import com.lexia.api.modules.expedientes.minutas.DocxMinutaRenderer;
import com.lexia.api.modules.expedientes.minutas.DocxPdfConverter;
import com.lexia.api.modules.expedientes.minutas.MinutaTemplateCatalog;
import com.lexia.api.modules.identity.AppUserRepository;
import com.lexia.api.modules.identity.AuditEvent;
import com.lexia.api.modules.identity.AuditEventRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpStatus;

/** Escritura compartida: la notaría destino comparte y el bufete de la remisión solo lee las compartidas. */
class NotaryEscrituraCompartidaTest {

  private static final UUID FIRMA = UUID.randomUUID();
  private static final UUID NOTARIA = UUID.randomUUID();
  private static final UUID OTRA_NOTARIA = UUID.randomUUID();
  private static final UUID OTRO_BUFETE = UUID.randomUUID();
  private static final UUID REMISION = UUID.randomUUID();
  private static final UUID OTRA_REMISION = UUID.randomUUID();
  private static final UUID USUARIO = UUID.randomUUID();
  private static final String CLAVE = "escrituras/compartida.docx";

  private final NotaryRemisionRepository remisiones = mock(NotaryRemisionRepository.class);
  private final NotaryEscrituraRepository escrituras = mock(NotaryEscrituraRepository.class);
  private final NotaryEscrituraCompartidaRepository compartidas =
      mock(NotaryEscrituraCompartidaRepository.class);
  private final AuditEventRepository auditoria = mock(AuditEventRepository.class);
  private final ExpedienteDocumentoStorage storage = mock(ExpedienteDocumentoStorage.class);
  private final List<NotaryEscrituraCompartida> compartidasGuardadas = new ArrayList<>();
  private final NotaryEscritura escritura = escritura(REMISION, "compartida", "[\"a\",\"b\"]");
  private final NotaryEscritura otraEscritura = escritura(OTRA_REMISION, "ajena", "[]");
  private final NotaryEscritura noCompartida = escritura(REMISION, "privada", "[]");
  private NotaryEscrituraService service;

  @BeforeEach
  void setUp() {
    NotaryRemision remision = remision(REMISION, FIRMA, NOTARIA);
    NotaryRemision otra = remision(OTRA_REMISION, FIRMA, OTRA_NOTARIA);
    when(remisiones.findById(REMISION)).thenReturn(Optional.of(remision));
    when(remisiones.findById(OTRA_REMISION)).thenReturn(Optional.of(otra));

    when(escrituras.findByIdAndRemisionId(any(), any()))
        .thenAnswer(
            llamada ->
                List.of(escritura, otraEscritura, noCompartida).stream()
                    .filter(e -> e.getId().equals(llamada.getArgument(0)))
                    .filter(e -> e.getRemisionId().equals(llamada.getArgument(1)))
                    .findFirst());
    when(escrituras.findByRemisionIdOrderByGeneratedAtDesc(REMISION))
        .thenReturn(List.of(escritura, noCompartida));

    when(compartidas.save(any()))
        .thenAnswer(
            llamada -> {
              NotaryEscrituraCompartida c = llamada.getArgument(0);
              compartidasGuardadas.add(c);
              return c;
            });
    when(compartidas.findByEscrituraId(any()))
        .thenAnswer(
            llamada ->
                compartidasGuardadas.stream()
                    .filter(c -> c.getEscrituraId().equals(llamada.getArgument(0)))
                    .findFirst());
    when(compartidas.findByRemisionIdOrderByCompartidaEnDesc(REMISION))
        .thenAnswer(
            llamada ->
                compartidasGuardadas.stream()
                    .filter(c -> c.getRemisionId().equals(REMISION))
                    .toList());
    when(storage.read(anyString())).thenReturn(new byte[] {1, 2, 3});

    service =
        new NotaryEscrituraService(
            mock(AuthorizationService.class),
            remisiones,
            mock(NotaryRemisionVersionRepository.class),
            escrituras,
            compartidas,
            mock(NotaryTenantProfileRepository.class),
            mock(NotaryLogoService.class),
            mock(DocxMinutaRenderer.class),
            mock(DocxPdfConverter.class),
            mock(MinutaTemplateCatalog.class),
            storage,
            mock(AppUserRepository.class),
            auditoria,
            new ObjectMapper());
    comoNotaria(NOTARIA);
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  @Test
  void notariaDestinoComparteUnaEscrituraYAudita() {
    NotaryDtos.EscrituraDto dto = service.compartir(REMISION, escritura.getId());

    assertTrue(dto.compartida());
    assertEquals(1, compartidasGuardadas.size());
    assertEquals("NOTARY_ESCRITURA_SHARED", ultimoEvento());
  }

  @Test
  void compartirDosVecesEsIdempotenteSinFilaNueva() {
    service.compartir(REMISION, escritura.getId());
    comoNotaria(NOTARIA);

    NotaryDtos.EscrituraDto segunda = service.compartir(REMISION, escritura.getId());

    assertTrue(segunda.compartida());
    assertEquals(1, compartidasGuardadas.size());
  }

  @Test
  void notariaAjenaNoPuedeCompartirDaNotFound() {
    comoNotaria(OTRA_NOTARIA);

    assertStatus(HttpStatus.NOT_FOUND, () -> service.compartir(REMISION, escritura.getId()));
    verify(compartidas, never()).save(any());
  }

  @Test
  void compartirEscrituraDeOtraRemisionDaNotFound() {
    assertStatus(HttpStatus.NOT_FOUND, () -> service.compartir(REMISION, otraEscritura.getId()));
    verify(compartidas, never()).save(any());
  }

  @Test
  void bufeteVeSoloLasEscriturasCompartidas() {
    service.compartir(REMISION, escritura.getId());
    comoBufete();

    List<NotaryDtos.EscrituraCompartidaDto> lista = service.compartidasConBufete(REMISION);

    assertEquals(1, lista.size());
    assertEquals(escritura.getId(), lista.get(0).id());
    assertEquals(2, lista.get(0).camposVacios());
  }

  @Test
  void bufeteNoAccedeAEscrituraNoCompartidaDaNotFound() {
    service.compartir(REMISION, escritura.getId());
    comoBufete();

    assertStatus(
        HttpStatus.NOT_FOUND,
        () -> service.archivoCompartido(REMISION, noCompartida.getId()));
  }

  @Test
  void bufeteAjenoNoAccedeANiLaRemisionNiSusEscriturasDaNotFound() {
    service.compartir(REMISION, escritura.getId());
    comoSesion(OTRO_BUFETE);

    assertStatus(HttpStatus.NOT_FOUND, () -> service.compartidasConBufete(REMISION));
    assertStatus(
        HttpStatus.NOT_FOUND, () -> service.archivoCompartido(REMISION, escritura.getId()));
  }

  @Test
  void notariaNoVeLaListaDeCompartidasDaNotFound() {
    service.compartir(REMISION, escritura.getId());
    comoNotaria(NOTARIA);

    assertStatus(HttpStatus.NOT_FOUND, () -> service.compartidasConBufete(REMISION));
    assertStatus(HttpStatus.NOT_FOUND, () -> service.compartidasConBufete(OTRA_REMISION));
  }

  @Test
  void lecturaDeBufeteAuditaYDevuelveElDocumento() {
    service.compartir(REMISION, escritura.getId());
    comoBufete();

    NotaryDtos.RemisionDocumentContent archivo =
        service.archivoCompartido(REMISION, escritura.getId());

    assertEquals(3, archivo.bytes().length);
    assertEquals("NOTARY_ESCRITURA_READ_BY_FIRM", ultimoEvento());
  }

  private static NotaryRemision remision(UUID id, UUID firma, UUID notaria) {
    NotaryRemision remision = mock(NotaryRemision.class);
    when(remision.getId()).thenReturn(id);
    when(remision.getFirmTenantId()).thenReturn(firma);
    when(remision.getNotaryTenantId()).thenReturn(notaria);
    return remision;
  }

  private static NotaryEscritura escritura(UUID remisionId, String nombre, String camposVacios) {
    NotaryEscritura escritura = mock(NotaryEscritura.class);
    when(escritura.getId()).thenReturn(UUID.randomUUID());
    when(escritura.getRemisionId()).thenReturn(remisionId);
    when(escritura.getVersionNo()).thenReturn(1);
    when(escritura.getFileName()).thenReturn(nombre + ".docx");
    when(escritura.getStorageRef()).thenReturn(CLAVE);
    when(escritura.getCamposVacios()).thenReturn(camposVacios);
    return escritura;
  }

  private void comoNotaria(UUID tenant) {
    comoSesion(tenant);
  }

  private void comoBufete() {
    comoSesion(FIRMA);
  }

  private void comoSesion(UUID tenant) {
    AuthContext.set(new AuthPrincipal(USUARIO, UUID.randomUUID(), tenant, UUID.randomUUID()));
  }

  private String ultimoEvento() {
    ArgumentCaptor<AuditEvent> captor = ArgumentCaptor.forClass(AuditEvent.class);
    verify(auditoria, atLeastOnce()).save(captor.capture());
    return captor.getValue().getEvent();
  }

  private static void assertStatus(HttpStatus esperado, Executable accion) {
    ApiException error = assertThrows(ApiException.class, accion);
    assertEquals(esperado, error.getStatus());
  }
}
