package com.lexia.api.modules.expedientes.revision;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.documentos.CaseDocumentoStore;
import com.lexia.api.modules.identity.AuditEventRepository;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class HallazgoResolucionServiceTest {

  private JdbcTemplate jdbc;
  private CaseDocumentoStore casos;
  private AuditEventRepository audit;
  private HallazgoResolucionService service;
  private final UUID tenant = UUID.randomUUID();
  private final UUID usuario = UUID.randomUUID();
  private final UUID expediente = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    jdbc = mock(JdbcTemplate.class);
    casos = mock(CaseDocumentoStore.class);
    audit = mock(AuditEventRepository.class);
    service = new HallazgoResolucionService(jdbc, casos, audit);
    AuthContext.set(new AuthPrincipal(usuario, UUID.randomUUID(), tenant, UUID.randomUUID()));
    when(casos.context(anyString())).thenReturn(mock(CaseDocumentoStore.CaseFileContext.class));
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  void notaObligatoriaDeAlMenosDiezCaracteres() {
    assertThrows(ApiException.class, () -> HallazgoResolucionService.validarNota(null));
    assertThrows(ApiException.class, () -> HallazgoResolucionService.validarNota("   corto  "));
    assertEquals(
        "Certificado recibido en notaría",
        HallazgoResolucionService.validarNota("  Certificado recibido en notaría  "));
  }

  @Test
  void claveDebeSerCodigoEnMayusculas() {
    assertEquals("GRAVAMEN_VIGENTE", HallazgoResolucionService.validarClave("GRAVAMEN_VIGENTE"));
    assertThrows(ApiException.class, () -> HallazgoResolucionService.validarClave("gravamen vigente"));
    assertThrows(ApiException.class, () -> HallazgoResolucionService.validarClave(""));
  }

  @Test
  void resolverGuardaPorClaveYAudita() {
    service.resolver(expediente, "GRAVAMEN_VIGENTE", "Minuta de cancelación verificada en notaría");
    verify(jdbc)
        .update(
            org.mockito.ArgumentMatchers.contains("ON CONFLICT (tenant_id, expediente_id, clave)"),
            any(), any(), any(), any(), any(), any(), any());
    verify(audit).save(any());
  }

  @Test
  void resolverRechazaNotaCortaSinTocarLaBase() {
    assertThrows(
        ApiException.class,
        () -> service.resolver(expediente, "GRAVAMEN_VIGENTE", "ok"));
    verify(jdbc, org.mockito.Mockito.never())
        .update(anyString(), any(), any(), any(), any(), any(), any(), any());
  }
}
