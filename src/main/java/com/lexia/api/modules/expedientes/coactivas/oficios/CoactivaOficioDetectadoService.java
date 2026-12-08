package com.lexia.api.modules.expedientes.coactivas.oficios;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.CoactivaPermisos;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaActuacion;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaActuacionRepository;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaPlantilla;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaPlantillaRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteRepository;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisis;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisisRepository;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnostico;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnosticoParser;
import com.lexia.api.modules.identity.AuthorizationService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Oficios que la IA encontró en el PDF del expediente (solo lectura) y registro opcional como oficio
 * de origen IA. El número se escribe en texto libre (puede ser de oficios viejos) y no ocupa la secuencia.
 */
@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaOficioDetectadoService {

  static final String TIPO_DOCUMENTO_OFICIO = "OFICIO";
  static final int MAX_NUMERO = 160;
  /** Plantillas de providencia de medidas y ratificación (no incluye oficios ni honorarios). */
  static final Set<String> PLANTILLAS_MEDIDAS =
      Set.of("embargo-banco", "ratificacion-gye", "ratificacion-portoviejo", "ratificacion-portoviejo-2", "ratificacion-chone");
  private static final ZoneId ZONA = ZoneId.of("America/Guayaquil");

  /** Un oficio detectado. {@code registrado} indica que ya existe como oficio IA del expediente. */
  public record Detectado(String tipoDocumento, Integer fojaInicio, Integer fojaFin, boolean registrado) {}

  public record Registro(Integer fojaInicio, Integer fojaFin, String numero) {}

  public record Registrado(UUID oficioId, String numero) {}

  private final AuthorizationService authorization;
  private final CoactivaOficioRepository oficios;
  private final CoactivaOficioExpedienteRepository vinculos;
  private final CoactivaExpedienteRepository expedientes;
  private final CoactivaAnalisisRepository analisis;
  private final CoactivaDiagnosticoParser parser;
  private final CoactivaActuacionRepository actuaciones;
  private final CoactivaPlantillaRepository plantillas;

  public CoactivaOficioDetectadoService(
      AuthorizationService authorization,
      CoactivaOficioRepository oficios,
      CoactivaOficioExpedienteRepository vinculos,
      CoactivaExpedienteRepository expedientes,
      CoactivaAnalisisRepository analisis,
      CoactivaDiagnosticoParser parser,
      CoactivaActuacionRepository actuaciones,
      CoactivaPlantillaRepository plantillas) {
    this.authorization = authorization;
    this.oficios = oficios;
    this.vinculos = vinculos;
    this.expedientes = expedientes;
    this.analisis = analisis;
    this.parser = parser;
    this.actuaciones = actuaciones;
    this.plantillas = plantillas;
  }

  /**
   * Fecha de la providencia de medidas: la del documento generado más reciente desde Actuación.
   * Vacía si el expediente no tiene una providencia de medidas generada.
   */
  @Transactional(readOnly = true)
  public Optional<LocalDate> fechaProvidenciaMedidas(UUID expedienteId) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    exigirExpediente(tenantId, expedienteId);
    for (CoactivaActuacion a : actuaciones.findByTenantIdAndExpedienteIdOrderByCreatedAtDesc(tenantId, expedienteId)) {
      if (a.getPlantillaId() == null || a.getCreatedAt() == null) continue;
      Optional<CoactivaPlantilla> p = plantillas.findByIdAndTenantIdAndActivoTrue(a.getPlantillaId(), tenantId);
      if (p.isPresent() && PLANTILLAS_MEDIDAS.contains(p.get().getCodigo())) {
        return Optional.of(a.getCreatedAt().atZone(ZONA).toLocalDate());
      }
    }
    return Optional.empty();
  }

  @Transactional(readOnly = true)
  public List<Detectado> listar(UUID expedienteId) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    exigirExpediente(tenantId, expedienteId);
    Set<String> registrados = registradosEn(tenantId, expedienteId);
    List<Detectado> salida = new ArrayList<>();
    for (CoactivaDiagnostico.Documento d : documentos(tenantId, expedienteId)) {
      salida.add(new Detectado(
          TIPO_DOCUMENTO_OFICIO, d.fojaInicio(), d.fojaFin(), registrados.contains(clave(d.fojaInicio(), d.fojaFin()))));
    }
    return salida;
  }

  @Transactional
  public Registrado registrar(UUID expedienteId, Registro body) {
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    exigirExpediente(tenantId, expedienteId);
    if (body == null) {
      throw ApiException.badRequest("Faltan los datos del oficio.");
    }
    String numero = CoactivaOficioNumero.normalizar(body.numero());
    if (numero.isBlank()) {
      throw ApiException.badRequest("Escribe el número tal como aparece en el PDF.");
    }
    if (numero.length() > MAX_NUMERO) {
      throw ApiException.badRequest("El número es demasiado largo.");
    }
    boolean detectado =
        documentos(tenantId, expedienteId).stream()
            .anyMatch(d -> Objects.equals(d.fojaInicio(), body.fojaInicio()) && Objects.equals(d.fojaFin(), body.fojaFin()));
    if (!detectado) {
      throw ApiException.badRequest("Ese oficio no aparece detectado en el expediente.");
    }
    if (registradosEn(tenantId, expedienteId).contains(clave(body.fojaInicio(), body.fojaFin()))) {
      throw ApiException.conflict("Este oficio ya está registrado.");
    }
    if (oficios.existsByTenantIdAndNumeroNormalizadoAndDeletedAtIsNull(tenantId, numero)) {
      throw ApiException.conflict("Ya existe un oficio con el número " + numero + ". Vincúlalo desde la pestaña Oficios.");
    }
    CoactivaOficio oficio =
        CoactivaOficio.detectadoPorIa(tenantId, numero, body.fojaInicio(), body.fojaFin(), principal.userId());
    oficios.save(oficio);
    vinculos.save(
        CoactivaOficioExpediente.vinculado(
            tenantId, oficio.getId(), expedienteId, CoactivaOficioExpediente.VINCULADO, principal.userId()));
    return new Registrado(oficio.getId(), numero);
  }

  private List<CoactivaDiagnostico.Documento> documentos(UUID tenantId, UUID expedienteId) {
    for (CoactivaAnalisis a : analisis.vigentesDe(tenantId, List.of(expedienteId))) {
      CoactivaDiagnostico diag = parser.parse(a.getResultado()).diagnostico();
      if (diag == null || diag.documentos() == null) {
        continue;
      }
      return diag.documentos().stream()
          .filter(d -> d.presente() && TIPO_DOCUMENTO_OFICIO.equalsIgnoreCase(d.tipo()))
          .toList();
    }
    return List.of();
  }

  /** Claves de fojas de los oficios IA ya registrados en el expediente. */
  private Set<String> registradosEn(UUID tenantId, UUID expedienteId) {
    List<UUID> ids =
        vinculos.findByTenantIdAndExpedienteIdIn(tenantId, List.of(expedienteId)).stream()
            .map(CoactivaOficioExpediente::getOficioId)
            .toList();
    if (ids.isEmpty()) {
      return Set.of();
    }
    return oficios.findByTenantIdAndIdInAndDeletedAtIsNull(tenantId, ids).stream()
        .filter(o -> CoactivaOficio.ORIGEN_IA.equals(o.getOrigen()))
        .map(o -> clave(o.getFojaInicio(), o.getFojaFin()))
        .collect(Collectors.toSet());
  }

  private static String clave(Integer fojaInicio, Integer fojaFin) {
    return fojaInicio + "|" + fojaFin;
  }

  private void exigirExpediente(UUID tenantId, UUID expedienteId) {
    if (expedientes.findByIdAndTenantIdAndDeletedAtIsNull(expedienteId, tenantId).isEmpty()) {
      throw ApiException.notFound("El expediente no existe.");
    }
  }
}
