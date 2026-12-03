package com.lexia.api.modules.expedientes.revision;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.documentos.CaseDocumentoStore;
import com.lexia.api.modules.identity.AuditEvent;
import com.lexia.api.modules.identity.AuditEventRepository;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Resolución manual de hallazgos por clave (p. ej. GRAVAMEN_VIGENTE). Un hallazgo resuelto no
 * cuenta para el semáforo. La resolución vive por clave: sobrevive a un reanálisis mientras el
 * hallazgo siga con la misma clave.
 */
@Service
public class HallazgoResolucionService {

  static final Pattern CLAVE = Pattern.compile("^[A-Z][A-Z0-9_]{2,119}$");
  static final int NOTA_MIN = 10;
  static final int NOTA_MAX = 2000;

  private final JdbcTemplate jdbc;
  private final CaseDocumentoStore casos;
  private final AuditEventRepository auditEvents;

  public HallazgoResolucionService(
      JdbcTemplate jdbc, CaseDocumentoStore casos, AuditEventRepository auditEvents) {
    this.jdbc = jdbc;
    this.casos = casos;
    this.auditEvents = auditEvents;
  }

  public record Resolucion(String clave, String nota, UUID resueltoPor, Instant resueltoEn) {}

  /** Valida clave y nota antes de tocar la base. La nota es obligatoria. */
  static String validarNota(String nota) {
    String limpia = nota == null ? "" : nota.trim();
    if (limpia.length() < NOTA_MIN) {
      throw ApiException.badRequest("La nota de resolución debe tener al menos " + NOTA_MIN + " caracteres.");
    }
    if (limpia.length() > NOTA_MAX) {
      throw ApiException.badRequest("La nota admite hasta " + NOTA_MAX + " caracteres.");
    }
    return limpia;
  }

  static String validarClave(String clave) {
    String limpia = clave == null ? "" : clave.trim();
    if (!CLAVE.matcher(limpia).matches()) {
      throw ApiException.badRequest("Clave de hallazgo inválida: " + limpia);
    }
    return limpia;
  }

  @Transactional
  public Resolucion resolver(UUID expedienteId, String clave, String nota) {
    AuthPrincipal principal = AuthContext.require();
    String k = validarClave(clave);
    String n = validarNota(nota);
    exigirExpediente(expedienteId);
    Instant ahora = Instant.now();
    jdbc.update(
        """
        INSERT INTO app.hallazgo_resolucion
            (id, tenant_id, expediente_id, clave, nota, resuelto_por, resuelto_en)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        ON CONFLICT (tenant_id, expediente_id, clave)
        DO UPDATE SET nota = EXCLUDED.nota,
                      resuelto_por = EXCLUDED.resuelto_por,
                      resuelto_en = EXCLUDED.resuelto_en
        """,
        UUID.randomUUID(),
        principal.tenantId(),
        expedienteId,
        k,
        n,
        principal.userId(),
        Timestamp.from(ahora));
    auditEvents.save(
        AuditEvent.of(
            principal.tenantId(), principal.userId(), "HALLAZGO_RESUELTO", "EXPEDIENTE", expedienteId, "OK", null, null));
    return new Resolucion(k, n, principal.userId(), ahora);
  }

  @Transactional(readOnly = true)
  public List<Resolucion> listar(UUID expedienteId) {
    AuthPrincipal principal = AuthContext.require();
    exigirExpediente(expedienteId);
    return jdbc.query(
        """
        SELECT clave, nota, resuelto_por, resuelto_en
          FROM app.hallazgo_resolucion
         WHERE tenant_id = ? AND expediente_id = ?
         ORDER BY resuelto_en
        """,
        (rs, row) ->
            new Resolucion(
                rs.getString("clave"),
                rs.getString("nota"),
                rs.getObject("resuelto_por", UUID.class),
                rs.getTimestamp("resuelto_en").toInstant()),
        principal.tenantId(),
        expedienteId);
  }

  private void exigirExpediente(UUID expedienteId) {
    if (casos.context(expedienteId.toString()) == null) {
      throw ApiException.notFound("Expediente no encontrado.");
    }
  }
}
