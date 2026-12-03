package com.lexia.api.modules.expedientes.revision;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.identity.AuditEvent;
import com.lexia.api.modules.identity.AuditEventRepository;
import com.lexia.api.modules.notifications.InAppNotificationService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pedido interno de un documento: aviso en la campana para el responsable del expediente. Sin
 * correo ni envíos externos.
 */
@Service
public class SolicitudDocumentoService {

  static final String TIPO_NOTIFICACION = "DOCUMENTO_SOLICITADO";
  static final int NOTA_MAX = 500;

  private final JdbcTemplate jdbc;
  private final LegalCaseRepository casos;
  private final InAppNotificationService notificaciones;
  private final AuditEventRepository auditEvents;

  public SolicitudDocumentoService(
      JdbcTemplate jdbc,
      LegalCaseRepository casos,
      InAppNotificationService notificaciones,
      AuditEventRepository auditEvents) {
    this.jdbc = jdbc;
    this.casos = casos;
    this.notificaciones = notificaciones;
    this.auditEvents = auditEvents;
  }

  @Transactional
  public void solicitar(UUID expedienteId, String codigoTipo, String nota) {
    AuthPrincipal principal = AuthContext.require();
    if (codigoTipo == null || codigoTipo.isBlank()) {
      throw ApiException.badRequest("Indica el tipo de documento a pedir.");
    }
    String tipo = codigoTipo.trim();
    String texto = nota == null ? "" : nota.trim();
    if (texto.length() > NOTA_MAX) {
      throw ApiException.badRequest("La nota admite hasta " + NOTA_MAX + " caracteres.");
    }
    var caso =
        casos
            .findByIdAndTenantIdAndDeletedAtIsNull(expedienteId, principal.tenantId())
            .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));
    if (caso.getResponsibleMembershipId() == null) {
      throw ApiException.badRequest("El expediente no tiene responsable asignado.");
    }
    List<UUID> usuarios =
        jdbc.query(
            "SELECT user_id FROM app.membership WHERE id = ? AND tenant_id = ?",
            (rs, row) -> rs.getObject("user_id", UUID.class),
            caso.getResponsibleMembershipId(),
            principal.tenantId());
    if (usuarios.isEmpty() || usuarios.get(0) == null) {
      throw ApiException.badRequest("No se encontró el usuario responsable.");
    }
    UUID responsable = usuarios.get(0);
    Map<String, String> params = new java.util.LinkedHashMap<>();
    params.put("expediente", caso.getCode());
    params.put("tipo", tipo);
    params.put("nota", texto);
    params.put("solicitadoPor", principal.userId() == null ? "" : principal.userId().toString());
    notificaciones.notifyOperaciones(
        principal.tenantId(),
        responsable,
        TIPO_NOTIFICACION,
        params,
        "/escrituracion/expedientes/" + expedienteId,
        null);
    auditEvents.save(
        AuditEvent.of(
            principal.tenantId(), principal.userId(), TIPO_NOTIFICACION, "EXPEDIENTE", expedienteId, "OK", null, null));
  }
}
