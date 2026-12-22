package com.lexia.api.modules.expedientes.coactivas.expediente;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.CoactivaPermisos;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegado;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegadoRepository;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisis;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisisRepository;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnostico;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnosticoParser;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaPersonasSincronizador;
import com.lexia.api.modules.identity.AuthorizationService;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;

import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Datos que la IA detectó en el análisis vigente y que el Resumen ofrece como «Sugerido por IA».
 *
 * <p>Confirmar escribe en la columna existente y nunca pisa un valor ya escrito. El delegado nunca se
 * asigna solo: si el nombre no coincide, la abogada elige de la lista o lo crea.
 */
@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaSugerenciasService {

  public static final String CAMPO_ETAPA = "ETAPA";
  public static final String CAMPO_FECHA_CITACION_OPI = "FECHA_CITACION_OPI";
  public static final String CAMPO_MONTO_ORIGINAL = "MONTO_ORIGINAL";
  public static final String CAMPO_DELEGADO = "DELEGADO";
  /** Solo se muestra: fecha_providencia no distingue la providencia de medidas. Sin confirmar. */
  public static final String CAMPO_FECHA_PROVIDENCIA = "FECHA_PROVIDENCIA";

  public static final String ESTADO_SUGERIDO = "SUGERIDO";
  public static final String ESTADO_YA_TIENE_VALOR = "YA_TIENE_VALOR";
  public static final String ESTADO_SIN_DATO = "SIN_DATO";
  public static final String ESTADO_SIN_COINCIDENCIA = "SIN_COINCIDENCIA";
  public static final String ESTADO_DETECTADO = "DETECTADO";

  public record Sugerencia(
      String campo,
      String etiqueta,
      String estado,
      String valorSugerido,
      String valorActual,
      UUID delegadoSugeridoId,
      String detalle) {}

  public record Sugerencias(List<Sugerencia> items) {}

  /**
   * Notificación OPI de una persona. {@code persona} es la clave (cédula normalizada o nombre sin
   * tildes); el medio es BOLETA, PERSONAL o CORREO.
   */
  public record Notificacion(String persona, String medio, LocalDate fecha, boolean firmada) {

    boolean valida() {
      return fecha != null && firmada;
    }
  }

  /** Citación completa de las personas del expediente. {@code fecha} es la última de las citadas. */
  public record Citacion(LocalDate fecha, List<String> citados, List<String> faltan) {}

  private final AuthorizationService authorization;
  private final CoactivaExpedienteRepository expedientes;
  private final CoactivaParticipanteRepository participantes;
  private final CoactivaAnalisisRepository analisis;
  private final CoactivaDiagnosticoParser parser;
  private final CoactivaDelegadoRepository delegados;
  private final CoactivaEventoRepository eventos;

  public CoactivaSugerenciasService(
      AuthorizationService authorization,
      CoactivaExpedienteRepository expedientes,
      CoactivaParticipanteRepository participantes,
      CoactivaAnalisisRepository analisis,
      CoactivaDiagnosticoParser parser,
      CoactivaDelegadoRepository delegados,
      CoactivaEventoRepository eventos) {
    this.authorization = authorization;
    this.expedientes = expedientes;
    this.participantes = participantes;
    this.analisis = analisis;
    this.parser = parser;
    this.delegados = delegados;
    this.eventos = eventos;
  }

  @Transactional(readOnly = true)
  public Sugerencias sugerencias(UUID expedienteId) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    CoactivaExpediente exp = requireExpediente(tenantId, expedienteId);
    return construir(tenantId, expedienteId, exp);
  }

  /** Confirma una sugerencia. {@code delegadoId} solo se usa cuando la IA nombra a alguien sin coincidencia. */
  @Transactional
  public Sugerencias confirmar(UUID expedienteId, String campo, UUID delegadoId) {
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    CoactivaExpediente exp = requireExpediente(tenantId, expedienteId);
    Sugerencia s = buscar(construir(tenantId, expedienteId, exp), campo);
    if (CAMPO_FECHA_PROVIDENCIA.equals(campo)) {
      throw ApiException.badRequest("La fecha de providencia de medidas solo se muestra; no se confirma.");
    }
    if (ESTADO_YA_TIENE_VALOR.equals(s.estado())) {
      throw ApiException.conflict("«" + s.etiqueta() + "» ya tiene un valor. No se sobrescribe desde la sugerencia.");
    }
    if (!ESTADO_SUGERIDO.equals(s.estado()) && !ESTADO_SIN_COINCIDENCIA.equals(s.estado())) {
      throw ApiException.badRequest("No hay «" + s.etiqueta() + "» sugerido que confirmar.");
    }
    switch (campo) {
      case CAMPO_ETAPA -> exp.confirmarEtapa(s.valorSugerido(), principal.userId());
      case CAMPO_FECHA_CITACION_OPI -> exp.setFechaCitacionOpi(LocalDate.parse(s.valorSugerido()));
      case CAMPO_MONTO_ORIGINAL -> exp.setMontoOriginal(new BigDecimal(s.valorSugerido()));
      case CAMPO_DELEGADO -> {
        UUID elegido = delegadoId != null ? delegadoId : s.delegadoSugeridoId();
        if (elegido == null) throw ApiException.badRequest("Elige un delegado de la lista.");
        CoactivaDelegado d =
            delegados
                .findByIdAndTenantIdAndDeletedAtIsNull(elegido, tenantId)
                .orElseThrow(() -> ApiException.notFound("Delegado no encontrado."));
        exp.setDelegadoId(d.getId());
      }
      default -> throw ApiException.badRequest("Campo de sugerencia desconocido.");
    }
    exp.touch(principal.userId());
    expedientes.save(exp);
    eventos.save(
        CoactivaEvento.create(
            tenantId, expedienteId, "SUGERENCIA_CONFIRMADA", "Confirmado desde la IA: " + s.etiqueta(), null, principal.userId()));
    return construir(tenantId, expedienteId, exp);
  }

  public record PersonasSincronizadas(int agregadas) {}

  /**
   * Agrega al expediente los intervinientes del último análisis que aún no están (segundo deudor,
   * codeudores y garantes). No llama a la IA ni modifica a quienes ya existen.
   */
  @Transactional
  public PersonasSincronizadas sincronizarPersonas(UUID expedienteId) {
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    requireExpediente(tenantId, expedienteId);
    Map<String, Object> datos = datosVigentes(tenantId, expedienteId);
    if (datos.isEmpty()) {
      throw ApiException.badRequest("El expediente no tiene un análisis de IA del que leer los intervinientes.");
    }
    int agregadas = new CoactivaPersonasSincronizador(participantes).sincronizar(tenantId, expedienteId, datos);
    if (agregadas > 0) {
      eventos.save(
          CoactivaEvento.create(
              tenantId,
              expedienteId,
              "PERSONAS_SINCRONIZADAS",
              "Intervinientes actualizados desde el análisis de IA",
              agregadas + (agregadas == 1 ? " persona agregada" : " personas agregadas"),
              principal.userId()));
    }
    return new PersonasSincronizadas(agregadas);
  }

  // --- Reglas puras (sin base de datos) -------------------------------------------------------

  /**
   * Fecha en que se completa la citación de una persona: la primera de estas que ocurra. PERSONAL
   * con fecha y firma, CORREO con fecha y firma, o la segunda BOLETA válida. Una sola boleta no cita.
   */
  public static Optional<LocalDate> completaCitacion(List<Notificacion> de) {
    LocalDate personal = primeraValida(de, "PERSONAL");
    LocalDate correo = primeraValida(de, "CORREO");
    List<LocalDate> boletas =
        de.stream().filter(n -> "BOLETA".equals(n.medio()) && n.valida()).map(Notificacion::fecha).sorted().toList();
    LocalDate segundaBoleta = boletas.size() >= 2 ? boletas.get(1) : null;
    return Stream.of(personal, correo, segundaBoleta).filter(f -> f != null).min(LocalDate::compareTo);
  }

  /** Citación del expediente: fecha = la última de las personas citadas; faltan las no citadas. */
  public static Citacion citacion(List<Notificacion> notificaciones, Map<String, String> personas) {
    Map<String, List<Notificacion>> porPersona = notificaciones.stream().collect(Collectors.groupingBy(Notificacion::persona));
    Set<String> todas = new LinkedHashSet<>(personas.keySet());
    todas.addAll(porPersona.keySet());
    List<String> citados = new ArrayList<>();
    List<String> faltan = new ArrayList<>();
    List<LocalDate> fechas = new ArrayList<>();
    for (String clave : todas) {
      Optional<LocalDate> fin = completaCitacion(porPersona.getOrDefault(clave, List.of()));
      if (fin.isPresent()) {
        citados.add(personas.getOrDefault(clave, clave));
        fechas.add(fin.get());
      } else {
        faltan.add(personas.getOrDefault(clave, clave));
      }
    }
    LocalDate fecha = fechas.stream().max(Comparator.naturalOrder()).orElse(null);
    return new Citacion(fecha, citados, faltan);
  }

  /**
   * Personas del expediente. {@code etiquetas}: clave → «NOMBRE (cédula)». {@code alias}: cédula o
   * nombre normalizado → clave, para que la misma persona no cuente dos veces.
   */
  public record Personas(Map<String, String> etiquetas, Map<String, String> alias) {

    public static Personas de(List<CoactivaParticipante> gente) {
      Map<String, String> etiquetas = new LinkedHashMap<>();
      Map<String, String> alias = new HashMap<>();
      for (CoactivaParticipante p : gente) {
        String cedula = digitos(p.getIdentificacion());
        String nombre = normalizar(p.getNombreCompleto());
        String clave = cedula.length() >= 6 ? cedula : nombre.isEmpty() ? null : nombre;
        if (clave == null) continue;
        etiquetas.putIfAbsent(clave, etiqueta(p.getNombreCompleto(), cedula));
        if (cedula.length() >= 6) alias.putIfAbsent(cedula, clave);
        if (!nombre.isEmpty()) alias.putIfAbsent(nombre, clave);
      }
      return new Personas(etiquetas, alias);
    }
  }

  /**
   * Lee {@code notificaciones_opi}. Cada notificación se asigna a la persona del expediente con su
   * cédula o, si no, con su nombre. Una persona que no está en el expediente se agrega a las
   * etiquetas con el nombre de la notificación. Entradas sin persona identificable se descartan.
   */
  public static List<Notificacion> leerNotificaciones(Object raw, Personas personas) {
    List<Notificacion> out = new ArrayList<>();
    if (!(raw instanceof List<?> lista)) return out;
    for (Object o : lista) {
      if (!(o instanceof Map<?, ?> m)) continue;
      String cedula = m.get("identificacion") instanceof String s ? digitos(s) : "";
      String persona = m.get("persona") instanceof String s ? s : "";
      String nombre = normalizar(persona);
      String clave;
      if (cedula.length() >= 6 && personas.alias().containsKey(cedula)) clave = personas.alias().get(cedula);
      else if (!nombre.isEmpty() && personas.alias().containsKey(nombre)) clave = personas.alias().get(nombre);
      else if (cedula.length() >= 6) clave = cedula;
      else if (!nombre.isEmpty()) clave = nombre;
      else continue;
      personas.etiquetas().putIfAbsent(clave, etiqueta(persona, cedula));
      String medio = m.get("medio") instanceof String s ? s.trim().toUpperCase(Locale.ROOT) : "";
      out.add(new Notificacion(clave, medio, fecha(m.get("fecha")), Boolean.TRUE.equals(m.get("firmada"))));
    }
    return out;
  }

  /** «NOMBRE (cédula)»; sin nombre, solo la cédula. */
  static String etiqueta(String nombre, String cedula) {
    String n = nombre == null ? "" : nombre.trim();
    String c = digitos(cedula);
    if (n.isEmpty()) return c;
    return c.length() >= 6 ? n + " (" + c + ")" : n;
  }

  private static String digitos(String s) {
    return s == null ? "" : s.replaceAll("\\D", "");
  }

  static LocalDate fecha(Object v) {
    if (!(v instanceof String s) || s.isBlank()) return null;
    try {
      return LocalDate.parse(s.trim());
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  static Optional<BigDecimal> monto(Object v) {
    if (v == null) return Optional.empty();
    String s = v.toString().replace("$", "").replace("USD", "").replace(" ", "").trim();
    if (s.isEmpty()) return Optional.empty();
    // Formato ecuatoriano «1.234,56» o simple «1234.56».
    if (s.contains(",") && s.lastIndexOf(',') > s.lastIndexOf('.')) s = s.replace(".", "").replace(',', '.');
    else s = s.replace(",", "");
    try {
      return Optional.of(new BigDecimal(s));
    } catch (NumberFormatException e) {
      return Optional.empty();
    }
  }

  /** Coincidencia exacta de nombre, sin tildes ni títulos. Nunca aproximada. */
  static Optional<CoactivaDelegado> coincidencia(String nombre, List<CoactivaDelegado> lista) {
    String buscado = normalizar(nombre);
    if (buscado.isEmpty()) return Optional.empty();
    List<CoactivaDelegado> exactos = lista.stream().filter(d -> normalizar(d.getNombre()).equals(buscado)).toList();
    return exactos.size() == 1 ? Optional.of(exactos.get(0)) : Optional.empty();
  }

  static String normalizar(String s) {
    if (s == null) return "";
    String sinTildes = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    String mayusculas = sinTildes.replaceAll("\\s+", " ").trim().toUpperCase(Locale.ROOT);
    // Títulos profesionales que la IA suele anteponer: «Abg. Luis Caicedo» = «Luis Caicedo».
    return mayusculas.replaceFirst("^(ABG|DR|DRA|ING|LCDO|LCDA|LIC|ECON|MSC|ECO)\\.?\\s+", "").trim();
  }

  private static LocalDate primeraValida(List<Notificacion> de, String medio) {
    return de.stream()
        .filter(n -> medio.equals(n.medio()) && n.valida())
        .map(Notificacion::fecha)
        .min(LocalDate::compareTo)
        .orElse(null);
  }

  // --- Construcción -----------------------------------------------------------------------------

  private Sugerencias construir(UUID tenantId, UUID expedienteId, CoactivaExpediente exp) {
    Map<String, Object> datos = datosVigentes(tenantId, expedienteId);
    List<Sugerencia> items = new ArrayList<>();

    items.add(etapa(exp));

    Personas personas =
        Personas.de(participantes.findByTenantIdAndExpedienteIdAndDeletedAtIsNullOrderByOrdenAsc(tenantId, expedienteId));
    List<Notificacion> notificaciones = leerNotificaciones(datos.get("notificaciones_opi"), personas);
    Citacion c = citacion(notificaciones, personas.etiquetas());
    items.add(citacionItem(exp, c));

    Optional<BigDecimal> montoIa = monto(datos.get("monto_credito_original"));
    items.add(
        sugerencia(
            CAMPO_MONTO_ORIGINAL,
            "Monto original",
            exp.getMontoOriginal() != null && exp.getMontoOriginal().signum() != 0 ? exp.getMontoOriginal().toPlainString() : null,
            montoIa.map(BigDecimal::toPlainString).orElse(null),
            "Monto del crédito original en el análisis"));

    items.add(delegadoItem(tenantId, exp, datos.get("nombre_delegado") instanceof String n ? n : null));

    Optional<LocalDate> providencia = Optional.ofNullable(fecha(datos.get("fecha_providencia")));
    items.add(
        new Sugerencia(
            CAMPO_FECHA_PROVIDENCIA,
            "Fecha de providencia de medidas",
            providencia.isPresent() ? ESTADO_DETECTADO : ESTADO_SIN_DATO,
            providencia.map(LocalDate::toString).orElse(null),
            null,
            null,
            "Dato detectado; sin confirmar hasta que la IA distinga la providencia de medidas"));

    return new Sugerencias(items);
  }

  private Sugerencia etapa(CoactivaExpediente exp) {
    if (exp.getEtapaVerificada() != null) {
      return new Sugerencia(CAMPO_ETAPA, "Etapa", ESTADO_YA_TIENE_VALOR, null, exp.getEtapaVerificada(), null, null);
    }
    if (exp.getEtapaSugeridaIa() == null) {
      return new Sugerencia(CAMPO_ETAPA, "Etapa", ESTADO_SIN_DATO, null, null, null, null);
    }
    return new Sugerencia(CAMPO_ETAPA, "Etapa", ESTADO_SUGERIDO, exp.getEtapaSugeridaIa(), null, null, "Detectada por la IA");
  }

  private Sugerencia citacionItem(CoactivaExpediente exp, Citacion c) {
    if (exp.getFechaCitacionOpi() != null) {
      return new Sugerencia(CAMPO_FECHA_CITACION_OPI, "Notificación OPI (citación)", ESTADO_YA_TIENE_VALOR, null,
          exp.getFechaCitacionOpi().toString(), null, null);
    }
    if (c.fecha() == null) {
      return new Sugerencia(CAMPO_FECHA_CITACION_OPI, "Notificación OPI (citación)", ESTADO_SIN_DATO, null, null, null,
          "Nadie está citado todavía: falta una notificación personal, un correo o dos boletas con fecha y firma.");
    }
    String detalle =
        c.faltan().isEmpty()
            ? "Todas las personas citadas. Última citación: " + String.join("; ", c.citados())
            : "Falta citar a: " + String.join("; ", c.faltan());
    return new Sugerencia(CAMPO_FECHA_CITACION_OPI, "Notificación OPI (citación)", ESTADO_SUGERIDO,
        c.fecha().toString(), null, null, detalle);
  }

  private Sugerencia delegadoItem(UUID tenantId, CoactivaExpediente exp, String nombreIa) {
    if (exp.getDelegadoId() != null) {
      String actual =
          delegados.findByIdAndTenantIdAndDeletedAtIsNull(exp.getDelegadoId(), tenantId).map(CoactivaDelegado::getNombre).orElse("(delegado)");
      return new Sugerencia(CAMPO_DELEGADO, "Delegado", ESTADO_YA_TIENE_VALOR, null, actual, null, null);
    }
    if (nombreIa == null || nombreIa.isBlank()) {
      return new Sugerencia(CAMPO_DELEGADO, "Delegado", ESTADO_SIN_DATO, null, null, null, null);
    }
    Optional<CoactivaDelegado> coincide = coincidencia(nombreIa, delegados.findByTenantIdAndDeletedAtIsNullOrderByNombreAsc(tenantId));
    if (coincide.isPresent()) {
      return new Sugerencia(CAMPO_DELEGADO, "Delegado", ESTADO_SUGERIDO, coincide.get().getNombre(), null, coincide.get().getId(),
          "La IA identificó al mismo delegado");
    }
    return new Sugerencia(CAMPO_DELEGADO, "Delegado", ESTADO_SIN_COINCIDENCIA, nombreIa, null, null,
        "La IA lo nombra, pero no coincide con un delegado. Elige uno de la lista o crea el delegado.");
  }

  private Sugerencia sugerencia(String campo, String etiqueta, String actual, String sugerido, String detalle) {
    if (actual != null) {
      return new Sugerencia(campo, etiqueta, ESTADO_YA_TIENE_VALOR, null, actual, null, null);
    }
    if (sugerido == null) {
      return new Sugerencia(campo, etiqueta, ESTADO_SIN_DATO, null, null, null, null);
    }
    return new Sugerencia(campo, etiqueta, ESTADO_SUGERIDO, sugerido, null, null, detalle);
  }

  private Map<String, Object> datosVigentes(UUID tenantId, UUID expedienteId) {
    for (CoactivaAnalisis a : analisis.vigentesDe(tenantId, List.of(expedienteId))) {
      CoactivaDiagnostico diag = parser.parse(a.getResultado()).diagnostico();
      if (diag != null && diag.datosExtraidos() != null) return diag.datosExtraidos();
    }
    return Map.of();
  }

  private static Sugerencia buscar(Sugerencias todas, String campo) {
    return todas.items().stream()
        .filter(s -> s.campo().equals(campo))
        .findFirst()
        .orElseThrow(() -> ApiException.badRequest("Campo de sugerencia desconocido."));
  }

  private CoactivaExpediente requireExpediente(UUID tenantId, UUID expedienteId) {
    return expedientes
        .findByIdAndTenantIdAndDeletedAtIsNull(expedienteId, tenantId)
        .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));
  }
}
