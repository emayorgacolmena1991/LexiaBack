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
import java.util.Locale;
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
  public record Detectado(
      String tipoDocumento, String tipo, String nombre, Integer fojaInicio, Integer fojaFin, String numero, boolean registrado) {}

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
          d.tipo(),
          tipoOficio(d.tipo()),
          nombreDocumento(d.tipo()),
          d.fojaInicio(),
          d.fojaFin(),
          d.numero(),
          registrados.contains(clave(d.fojaInicio(), d.fojaFin()))));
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
          .filter(d -> d.presente() && esOficio(d.tipo()))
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

  /** Tipos de oficio del análisis: OFICIO, OFICIO_RETENCION_SB_SEPS, OFICIO_TRANSITO_…, OFICIO_REGISTRO_PROPIEDAD… */
  static boolean esOficio(String tipo) {
    if (tipo == null) return false;
    String t = tipo.trim().toUpperCase(Locale.ROOT);
    return t.equals(TIPO_DOCUMENTO_OFICIO) || t.startsWith(TIPO_DOCUMENTO_OFICIO + "_");
  }

  /** Código de pestaña según las palabras del tipo; null si no se reconoce. SB gana si aparece junto a SEPS. */
  static String tipoOficio(String tipo) {
    if (tipo == null) return null;
    Set<String> palabras = Set.copyOf(List.of(tipo.toUpperCase(Locale.ROOT).replace('_', ' ').trim().split("\s+")));
    if (palabras.contains("SB")) return "SB";
    if (palabras.contains("SEPS")) return "SEPS";
    if (palabras.stream().anyMatch(Set.of("TRANSITO", "ANT", "ATM", "EMOV", "CTE")::contains)) return "ANT";
    if (palabras.stream().anyMatch(Set.of("REGISTRO", "PROPIEDAD", "REGISTRADOR")::contains)) return "EBI";
    return null;
  }

  /** Nombre como lo muestra la pantalla de documentos: {@code OFICIO_RETENCION_SB_SEPS} → {@code Oficio retencion sb seps}. */
  static String nombreDocumento(String tipo) {
    if (tipo == null) return "";
    String t = tipo.replace('_', ' ').trim().toLowerCase(Locale.ROOT);
    return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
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
