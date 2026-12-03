package com.lexia.api.modules.expedientes.revision;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.caso.LegalCase;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.identity.AuditEventRepository;
import com.lexia.api.modules.notifications.InAppNotificationService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class SolicitudDocumentoServiceTest {

  private LegalCaseRepository casos;
  private JdbcTemplate jdbc;
  private InAppNotificationService notificaciones;
  private SolicitudDocumentoService service;
  private final UUID tenant = UUID.randomUUID();
  private final UUID solicitante = UUID.randomUUID();
  private final UUID expediente = UUID.randomUUID();
  private final UUID membresiaResponsable = UUID.randomUUID();
  private final UUID usuarioResponsable = UUID.randomUUID();

  @BeforeEach
  void setUp() {
    casos = mock(LegalCaseRepository.class);
    jdbc = mock(JdbcTemplate.class);
    notificaciones = mock(InAppNotificationService.class);
    service =
        new SolicitudDocumentoService(jdbc, casos, notificaciones, mock(AuditEventRepository.class));
    AuthContext.set(new AuthPrincipal(solicitante, UUID.randomUUID(), tenant, UUID.randomUUID()));
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  @Test
  void notificaAlResponsableConTipoYNota() {
    LegalCase caso = mock(LegalCase.class);
    when(caso.getResponsibleMembershipId()).thenReturn(membresiaResponsable);
    when(caso.getCode()).thenReturn("LEX-2026-079");
    when(casos.findByIdAndTenantIdAndDeletedAtIsNull(expediente, tenant))
        .thenReturn(Optional.of(caso));
    when(jdbc.query(anyString(), any(org.springframework.jdbc.core.RowMapper.class), any(), any()))
        .thenReturn(List.of(usuarioResponsable));

    service.solicitar(expediente, "CEDULA_VENDEDOR", "Escaneo ilegible, pedir original");

    verify(notificaciones)
        .notifyOperaciones(
            eq(tenant),
            eq(usuarioResponsable),
            eq("DOCUMENTO_SOLICITADO"),
            any(Map.class),
            anyString(),
            any());
  }

  @Test
  void rechazaExpedienteSinResponsable() {
    LegalCase caso = mock(LegalCase.class);
    when(caso.getResponsibleMembershipId()).thenReturn(null);
    when(casos.findByIdAndTenantIdAndDeletedAtIsNull(expediente, tenant))
        .thenReturn(Optional.of(caso));

    assertThrows(
        ApiException.class,
        () -> service.solicitar(expediente, "CEDULA_VENDEDOR", "nota"));
  }
}
