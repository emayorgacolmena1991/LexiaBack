package com.lexia.api.modules.expedientes.coactivas.expediente;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.CoactivaPermisos;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisis;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisisRepository;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnostico;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnosticoParser;
import com.lexia.api.modules.identity.AuthorizationService;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Checklist de Actuación: «hecho» = archivo aprobado o ítem validado aquí. La validación puede venir
 * de la IA (solo si la IA identificó el documento) o hacerse a mano. Siempre queda quién y cuándo.
 */
@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaChecklistService {

  public static final String EVENTO_VALIDADO_IA = "CHECKLIST_VALIDADO_IA";
  public static final String EVENTO_VALIDADO_MANUAL = "CHECKLIST_VALIDADO_MANUAL";

  public record ItemEstado(
      String codigo,
      String etiqueta,
      boolean detectadoIa,
      boolean tieneEquivalencia,
      boolean validado,
      String origen,
      UUID validadoPor,
      Instant validadoAt) {}

  public record Estado(List<ItemEstado> items) {}

  private final AuthorizationService authorization;
  private final CoactivaExpedienteRepository expedientes;
  private final CoactivaAnalisisRepository analisis;
  private final CoactivaDiagnosticoParser parser;
  private final CoactivaChecklistValidacionRepository validaciones;
  private final CoactivaEventoRepository eventos;

  public CoactivaChecklistService(
      AuthorizationService authorization,
      CoactivaExpedienteRepository expedientes,
      CoactivaAnalisisRepository analisis,
      CoactivaDiagnosticoParser parser,
      CoactivaChecklistValidacionRepository validaciones,
      CoactivaEventoRepository eventos) {
    this.authorization = authorization;
    this.expedientes = expedientes;
    this.analisis = analisis;
    this.parser = parser;
    this.validaciones = validaciones;
    this.eventos = eventos;
  }

  @Transactional(readOnly = true)
  public Estado estado(UUID expedienteId) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    requireExpediente(tenantId, expedienteId);
    return construir(tenantId, expedienteId);
  }

  /** Valida en un clic los ítems que la IA detectó. Un ítem no detectado o sin equivalencia se rechaza. */
  @Transactional
  public Estado validarIa(UUID expedienteId, List<String> codigos) {
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    requireExpediente(tenantId, expedienteId);
    Set<String> detectados = tiposIa(tenantId, expedienteId);
    Map<String, CoactivaChecklistValidacion> ya = actuales(tenantId, expedienteId);
    for (String codigo : new HashSet<>(codigos)) {
      CoactivaChecklistMapa.Item item = item(codigo);
      if (!item.tieneEquivalencia() || !item.detectadoPor(detectados)) {
        throw ApiException.badRequest("El ítem «" + item.etiqueta() + "» no está detectado por la IA en este expediente.");
      }
      if (ya.containsKey(codigo)) continue;
      guardar(tenantId, expedienteId, item, CoactivaChecklistValidacion.ORIGEN_IA, principal.userId(), EVENTO_VALIDADO_IA);
    }
    return construir(tenantId, expedienteId);
  }

  /** Validación a mano de cualquier ítem del checklist. */
  @Transactional
  public Estado validarManual(UUID expedienteId, String codigo) {
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    requireExpediente(tenantId, expedienteId);
    CoactivaChecklistMapa.Item item = item(codigo);
    if (actuales(tenantId, expedienteId).containsKey(codigo)) {
      throw ApiException.conflict("El ítem ya está validado.");
    }
    guardar(tenantId, expedienteId, item, CoactivaChecklistValidacion.ORIGEN_MANUAL, principal.userId(), EVENTO_VALIDADO_MANUAL);
    return construir(tenantId, expedienteId);
  }

  private void guardar(UUID tenantId, UUID expedienteId, CoactivaChecklistMapa.Item item, String origen, UUID usuario, String evento) {
    validaciones.save(CoactivaChecklistValidacion.nueva(tenantId, expedienteId, item.codigo(), origen, usuario));
    eventos.save(
        CoactivaEvento.create(
            tenantId,
            expedienteId,
            evento,
            "Checklist: " + item.etiqueta() + (CoactivaChecklistValidacion.ORIGEN_IA.equals(origen) ? " (aceptado de IA)" : ""),
            null,
            usuario));
  }

  private Estado construir(UUID tenantId, UUID expedienteId) {
    Set<String> detectados = tiposIa(tenantId, expedienteId);
    Map<String, CoactivaChecklistValidacion> validados = actuales(tenantId, expedienteId);
    List<ItemEstado> items = new ArrayList<>();
    for (CoactivaChecklistMapa.Item item : CoactivaChecklistMapa.ITEMS) {
      CoactivaChecklistValidacion v = validados.get(item.codigo());
      items.add(
          new ItemEstado(
              item.codigo(),
              item.etiqueta(),
              item.detectadoPor(detectados),
              item.tieneEquivalencia(),
              v != null,
              v == null ? null : v.getOrigen(),
              v == null ? null : v.getValidadoPor(),
              v == null ? null : v.getValidadoAt()));
    }
    return new Estado(items);
  }

  private Map<String, CoactivaChecklistValidacion> actuales(UUID tenantId, UUID expedienteId) {
    return validaciones.findByTenantIdAndExpedienteId(tenantId, expedienteId).stream()
        .collect(Collectors.toMap(CoactivaChecklistValidacion::getItemCodigo, Function.identity(), (a, b) -> a));
  }

  /** Tipos que la IA marcó como presentes en el análisis vigente del expediente. */
  private Set<String> tiposIa(UUID tenantId, UUID expedienteId) {
    Set<String> tipos = new HashSet<>();
    Collection<UUID> ids = List.of(expedienteId);
    for (CoactivaAnalisis a : analisis.vigentesDe(tenantId, ids)) {
      CoactivaDiagnosticoParser.Parse parse = parser.parse(a.getResultado());
      CoactivaDiagnostico diag = parse.diagnostico();
      if (diag == null || diag.documentos() == null) continue;
      diag.documentos().stream().filter(CoactivaDiagnostico.Documento::presente).forEach(d -> tipos.add(d.tipo()));
    }
    return tipos;
  }

  private void requireExpediente(UUID tenantId, UUID expedienteId) {
    if (expedientes.findByIdAndTenantIdAndDeletedAtIsNull(expedienteId, tenantId).isEmpty()) {
      throw ApiException.notFound("Expediente no encontrado.");
    }
  }

  private static CoactivaChecklistMapa.Item item(String codigo) {
    return CoactivaChecklistMapa.porCodigo(codigo)
        .orElseThrow(() -> ApiException.badRequest("Ítem de checklist desconocido."));
  }
}
