package com.lexia.api.modules.expedientes.coactivas.oficios;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.CoactivaPermisos;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficinaRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipante;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipanteRepository;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioSugerencias.Candidato;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioSugerencias.Pedido;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.CedulaDeudor;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.CrearOficio;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.DesdeMedidas;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.EditarOficio;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.JuicioItem;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.LineaItem;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.LineaNueva;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.EditarOficioCompleto;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.NuevoOficio;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.OficioItem;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.RegistrarOficio;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.Siguiente;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.identity.TenantParameter;
import com.lexia.api.modules.identity.TenantParameterRepository;
import java.time.LocalDate;
import java.util.Objects;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Oficios: lista por tipo, oficios de un expediente, edición rápida, vínculos y numeración. */
@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaOficioService {

  /** Siglas del estudio y entidad del número de oficio (tenant_parameter, V134). */
  public static final String PARAM_SIGLAS = "coactivas_oficio_siglas";
  public static final String PARAM_ENTIDAD = "coactivas_oficio_entidad";

  /** Tope de juicios por vínculo en lote. */
  static final int MAX_LOTE = 500;

  private final AuthorizationService authorization;
  private final CoactivaOficioRepository oficios;
  private final CoactivaOficioExpedienteRepository vinculos;
  private final CoactivaOficioEmbargoRepository lineas;
  private final CoactivaExpedienteRepository expedientes;
  private final CoactivaOficinaRepository oficinas;
  private final TenantParameterRepository parametros;
  private final CoactivaParticipanteRepository participantes;
  private final CoactivaOficioSugerencias sugerencias;
  private final ZoneId zona;

  public CoactivaOficioService(
      AuthorizationService authorization,
      CoactivaOficioRepository oficios,
      CoactivaOficioExpedienteRepository vinculos,
      CoactivaOficioEmbargoRepository lineas,
      CoactivaExpedienteRepository expedientes,
      CoactivaOficinaRepository oficinas,
      TenantParameterRepository parametros,
      CoactivaParticipanteRepository participantes,
      CoactivaOficioSugerencias sugerencias,
      @Value("${lexia.coactivas.plantillas.zona-horaria:America/Guayaquil}") String zonaHoraria) {
    this.authorization = authorization;
    this.oficios = oficios;
    this.vinculos = vinculos;
    this.lineas = lineas;
    this.expedientes = expedientes;
    this.oficinas = oficinas;
    this.parametros = parametros;
    this.participantes = participantes;
    this.sugerencias = sugerencias;
    this.zona = ZoneId.of(zonaHoraria);
  }

  /**
   * Cédula del coactivado principal (DEUDOR de menor orden) de los juicios vinculados a cada oficio.
   * Clave: id del oficio. Sin juicio con deudor identificado, el oficio no aparece.
   */
  @Transactional(readOnly = true)
  public Map<UUID, String> cedulasPrincipales(Collection<OficioItem> items) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    Set<UUID> expedienteIds = new LinkedHashSet<>();
    for (OficioItem o : items) {
      if (o.juicios() != null) o.juicios().forEach(j -> { if (j.expedienteId() != null) expedienteIds.add(j.expedienteId()); });
    }
    if (expedienteIds.isEmpty()) return Map.of();
    Map<UUID, CoactivaParticipante> principal = new HashMap<>();
    for (CoactivaParticipante p : participantes.findByTenantIdAndExpedienteIdInAndDeletedAtIsNull(tenantId, expedienteIds)) {
      if (!CoactivaParticipante.DEUDOR.equals(p.getRol()) || p.getIdentificacion() == null || p.getIdentificacion().isBlank()) continue;
      principal.merge(p.getExpedienteId(), p, (a, b) -> b.getOrden() < a.getOrden() ? b : a);
    }
    Map<UUID, String> porExpediente = new HashMap<>();
    principal.forEach((expedienteId, p) -> porExpediente.put(expedienteId, p.getIdentificacion()));
    Set<UUID> sinCedula = new LinkedHashSet<>(expedienteIds);
    sinCedula.removeAll(porExpediente.keySet());
    if (!sinCedula.isEmpty()) {
      // Sin participante con cédula: la que leyó la IA en el análisis vigente.
      porExpediente.putAll(sugerencias.cedulasIa(tenantId, sinCedula));
    }
    Map<UUID, String> salida = new HashMap<>();
    for (OficioItem o : items) {
      if (o.juicios() == null) continue;
      o.juicios().stream()
          .map(j -> porExpediente.get(j.expedienteId()))
          .filter(Objects::nonNull)
          .findFirst()
          .ifPresent(cedula -> salida.put(o.id(), cedula));
    }
    return salida;
  }

  /** Cédula del coactivado principal del expediente y de dónde sale: participante o análisis de IA. */
  @Transactional(readOnly = true)
  public CedulaDeudor cedulaDeudor(UUID expedienteId) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    if (expedientes.findByIdAndTenantIdAndDeletedAtIsNull(expedienteId, tenantId).isEmpty()) {
      throw ApiException.notFound("El expediente no existe.");
    }
    Optional<CoactivaParticipante> deudor =
        participantes.findByTenantIdAndExpedienteIdAndDeletedAtIsNullOrderByOrdenAsc(tenantId, expedienteId).stream()
            .filter(p -> CoactivaParticipante.DEUDOR.equals(p.getRol()) && !blank(p.getIdentificacion()))
            .findFirst();
    if (deudor.isPresent()) {
      return new CedulaDeudor(deudor.get().getIdentificacion(), "PARTICIPANTE");
    }
    String ia = sugerencias.cedulasIa(tenantId, List.of(expedienteId)).get(expedienteId);
    return ia == null ? new CedulaDeudor(null, null) : new CedulaDeudor(ia, "ANALISIS_IA");
  }

  /** Juicios de la oficina con providencia de medidas en esa fecha (mismo criterio que la importación). */
  @Transactional(readOnly = true)
  public List<UUID> juiciosPorProvidencia(String oficinaCodigo, LocalDate fecha) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    if (oficinaCodigo == null || oficinaCodigo.isBlank() || fecha == null) return List.of();
    Map<Pedido, List<Candidato>> r = sugerencias.buscar(tenantId, List.of(new Pedido(oficinaCodigo, fecha)));
    return r.values().stream().flatMap(List::stream).map(Candidato::expedienteId).distinct().toList();
  }

  /** {@code tipo}: un código (SB, SEPS…), TRANSITO (ANT/ATM/EMOV/CTE) o null (todos). */
  @Transactional(readOnly = true)
  public List<OficioItem> listar(Integer anio, String tipo, String oficina, boolean soloRevision) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    List<CoactivaOficio> lista =
        oficios.buscar(tenantId, anio, tipos(tipo), blank(oficina) ? null : oficina.trim().toUpperCase(Locale.ROOT), soloRevision);
    return items(tenantId, lista);
  }

  @Transactional(readOnly = true)
  public List<OficioItem> delExpediente(UUID expedienteId) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    exigirExpediente(tenantId, expedienteId);
    Set<UUID> ids =
        vinculos.findByTenantIdAndExpedienteIdIn(tenantId, List.of(expedienteId)).stream()
            .map(CoactivaOficioExpediente::getOficioId)
            .collect(Collectors.toCollection(LinkedHashSet::new));
    if (ids.isEmpty()) {
      return List.of();
    }
    List<CoactivaOficio> lista = new ArrayList<>(oficios.findByTenantIdAndIdInAndDeletedAtIsNull(tenantId, ids));
    lista.sort(Comparator.comparing(CoactivaOficio::getAnio, Comparator.nullsFirst(Comparator.<Integer>naturalOrder()))
        .thenComparing(CoactivaOficio::getTipo, Comparator.nullsFirst(Comparator.<String>naturalOrder()))
        .thenComparing(CoactivaOficio::getSecuencial, Comparator.nullsFirst(Comparator.<Integer>naturalOrder()))
        .reversed());
    return items(tenantId, lista);
  }

  @Transactional
  public OficioItem editar(UUID id, EditarOficio body) {
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    AuthPrincipal principal = AuthContext.require();
    CoactivaOficio oficio = exigir(principal.tenantId(), id);
    if (body == null) {
      throw ApiException.badRequest("Faltan los datos del oficio.");
    }
    oficio.editar(body.nroTramite(), body.fechaEnvio(), body.respuestaNumero(), body.respuestaFecha(), principal.userId());
    oficios.save(oficio);
    return items(principal.tenantId(), List.of(oficio)).get(0);
  }

  /** La abogada revisó los motivos (repetido, fecha ilegible…): el oficio sale de «por revisar». */
  @Transactional
  public OficioItem marcarRevisado(UUID id) {
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    AuthPrincipal principal = AuthContext.require();
    CoactivaOficio oficio = exigir(principal.tenantId(), id);
    oficio.limpiarRevision();
    oficio.tocar(principal.userId());
    oficios.save(oficio);
    return items(principal.tenantId(), List.of(oficio)).get(0);
  }

  /** Vincula varios juicios a la vez; las sugerencias que ya existían quedan confirmadas. */
  @Transactional
  public OficioItem vincular(UUID id, Collection<UUID> expedienteIds) {
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    CoactivaOficio oficio = exigir(tenantId, id);
    Set<UUID> pedidos = expedienteIds == null ? new LinkedHashSet<>() : new LinkedHashSet<>(expedienteIds);
    pedidos.remove(null);
    if (pedidos.isEmpty()) {
      throw ApiException.badRequest("Elige al menos un juicio.");
    }
    if (pedidos.size() > MAX_LOTE) {
      throw ApiException.badRequest("Máximo %d juicios por vez.".formatted(MAX_LOTE));
    }
    // Regla 1.5: todos del tenant; si falta uno, 404 sin decir cuál existe en otro lado.
    if (expedientes.findByTenantIdAndIdInAndDeletedAtIsNull(tenantId, pedidos).size() != pedidos.size()) {
      throw ApiException.notFound("Expediente no encontrado.");
    }
    Map<UUID, CoactivaOficioExpediente> actuales =
        vinculos.findByTenantIdAndOficioIdIn(tenantId, List.of(oficio.getId())).stream()
            .collect(Collectors.toMap(CoactivaOficioExpediente::getExpedienteId, Function.identity()));
    List<CoactivaOficioExpediente> guardar = new ArrayList<>();
    for (UUID expedienteId : pedidos) {
      CoactivaOficioExpediente v = actuales.get(expedienteId);
      if (v == null) {
        guardar.add(CoactivaOficioExpediente.vinculado(tenantId, oficio.getId(), expedienteId, CoactivaOficioExpediente.MANUAL, principal.userId()));
      } else if (v.sugerido()) {
        v.confirmar(principal.userId());
        guardar.add(v);
      }
    }
    vinculos.saveAll(guardar);
    return items(tenantId, List.of(oficio)).get(0);
  }

  @Transactional
  public OficioItem confirmar(UUID id, UUID expedienteId) {
    return vincular(id, List.of(expedienteId));
  }

  /** Quita el juicio del oficio (sugerencia descartada o vínculo equivocado). */
  @Transactional
  public OficioItem desvincular(UUID id, UUID expedienteId) {
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    UUID tenantId = AuthContext.require().tenantId();
    CoactivaOficio oficio = exigir(tenantId, id);
    CoactivaOficioExpediente v =
        vinculos
            .findByTenantIdAndOficioIdAndExpedienteId(tenantId, oficio.getId(), expedienteId)
            .orElseThrow(() -> ApiException.notFound("Ese juicio no está en el oficio."));
    vinculos.delete(v);
    return items(tenantId, List.of(oficio)).get(0);
  }

  /** Próximo número de un tipo y año, sin reservarlo. */
  @Transactional(readOnly = true)
  public Siguiente siguiente(String tipo, Integer anio) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    String t = tipo(tipo);
    int a = anio == null ? LocalDate.now(zona).getYear() : anio;
    int ultimo = Math.max(valor(oficios.ultimoReservado(tenantId, t, a)), valor(oficios.maximoSecuencial(tenantId, t, a)));
    return new Siguiente(t, a, ultimo + 1, numero(tenantId, ultimo + 1, a, t));
  }

  /** Reserva el siguiente número y crea el oficio (origen LEXIA). */
  /** Registro a mano: número reservado o número especial; los campos opcionales se guardan después. */
  @Transactional
  public OficioItem registrarManual(RegistrarOficio body) {
    if (body == null) {
      throw ApiException.badRequest("Faltan los datos del oficio.");
    }
    OficioItem base =
        blank(body.numeroManual())
            ? crear(new CrearOficio(body.tipo(), body.anio(), body.oficinaCodigo(), body.objetivo(), body.entidadDestino(),
                body.fechaProvidencia(), body.fechaOficio(), body.expedienteIds()))
            : registrarNumeroEspecial(body);
    if (body.nroTramite() != null || body.fechaEnvio() != null || body.respuestaNumero() != null || body.respuestaFecha() != null) {
      base = editar(base.id(), new EditarOficio(
          blank(body.nroTramite()) ? null : body.nroTramite().trim(),
          body.fechaEnvio(),
          blank(body.respuestaNumero()) ? null : body.respuestaNumero().trim(),
          body.respuestaFecha()));
    }
    return base;
  }

  private OficioItem registrarNumeroEspecial(RegistrarOficio body) {
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    String literal = body.numeroManual().trim();
    CoactivaOficioNumero n =
        CoactivaOficioNumero.leer(literal)
            .orElseThrow(() -> ApiException.badRequest("El número debe tener la forma NNNN-AAAA-SIGLAS-TIPO-ENTIDAD."));
    String t = tipo(body.tipo());
    if (!t.equals(n.tipo())) {
      throw ApiException.badRequest("El número no corresponde al tipo " + t + ".");
    }
    if (oficios.existsByTenantIdAndTipoAndAnioAndSecuencialAndOrigenNotAndDeletedAtIsNull(
            tenantId, t, n.anio(), n.secuencial(), CoactivaOficio.IMPORTADO)
        || oficios.existsByTenantIdAndNumeroNormalizadoAndDeletedAtIsNull(tenantId, CoactivaOficioNumero.normalizar(literal))) {
      throw ApiException.conflict("Ya existe un oficio con el número " + literal + ".");
    }
    String oficina = blank(body.oficinaCodigo()) ? null : body.oficinaCodigo().trim().toUpperCase(Locale.ROOT);
    String nombreOficina = null;
    if (oficina != null) {
      var encontrada = oficinas.findByTenantIdAndCodigo(tenantId, oficina);
      if (encontrada.isEmpty()) {
        throw ApiException.badRequest("La oficina " + oficina + " no existe.");
      }
      nombreOficina = encontrada.get().getNombre();
    }
    CoactivaOficio oficio = CoactivaOficio.create(tenantId, n, literal, CoactivaOficio.MANUAL, principal.userId());
    oficio.datosNuevos(oficina, nombreOficina, body.objetivo(), body.entidadDestino(), body.fechaProvidencia(), body.fechaOficio());
    oficios.saveAndFlush(oficio);
    if (body.expedienteIds() != null && !body.expedienteIds().isEmpty()) {
      return vincular(oficio.getId(), body.expedienteIds());
    }
    return items(tenantId, List.of(oficio)).get(0);
  }

  /** Oficios LEXIA/MANUAL del mismo tipo, fecha de providencia y oficina que aún no se han enviado. */
  @Transactional(readOnly = true)
  public List<OficioItem> agrupables(String tipo, LocalDate fechaProvidencia, String oficinaCodigo) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    if (fechaProvidencia == null || blank(oficinaCodigo)) {
      return List.of();
    }
    List<CoactivaOficio> lista =
        oficios.findByTenantIdAndTipoAndFechaProvidenciaAndOficinaCodigoAndFechaEnvioIsNullAndOrigenNotAndDeletedAtIsNull(
            tenantId, tipo(tipo), fechaProvidencia, oficinaCodigo.trim().toUpperCase(Locale.ROOT), CoactivaOficio.IMPORTADO);
    return items(tenantId, lista.stream().filter(o -> !CoactivaOficio.ORIGEN_IA.equals(o.getOrigen())).toList());
  }

  /**
   * Crea un oficio desde las medidas de los expedientes, o agrega los expedientes a uno agrupable existente.
   * El agrupado debe coincidir en tipo, fecha de providencia y oficina, y no estar enviado.
   */
  @Transactional
  public OficioItem desdeMedidas(DesdeMedidas body) {
    if (body == null || body.expedienteIds() == null || body.expedienteIds().isEmpty()) {
      throw ApiException.badRequest("Selecciona al menos un expediente.");
    }
    if (body.agregarAOficioId() == null) {
      Integer anio = body.fechaProvidencia() == null ? null : body.fechaProvidencia().getYear();
      return crear(new CrearOficio(body.tipo(), anio, body.oficinaCodigo(), null, body.entidadDestino(),
          body.fechaProvidencia(), null, body.expedienteIds()));
    }
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    UUID tenantId = AuthContext.require().tenantId();
    CoactivaOficio existente = exigir(tenantId, body.agregarAOficioId());
    boolean coincide = tipo(body.tipo()).equals(existente.getTipo())
        && Objects.equals(body.fechaProvidencia(), existente.getFechaProvidencia())
        && Objects.equals(body.oficinaCodigo() == null ? null : body.oficinaCodigo().trim().toUpperCase(Locale.ROOT), existente.getOficinaCodigo())
        && existente.getFechaEnvio() == null;
    if (!coincide || CoactivaOficio.IMPORTADO.equals(existente.getOrigen()) || CoactivaOficio.ORIGEN_IA.equals(existente.getOrigen())) {
      throw ApiException.badRequest("Ese oficio no coincide con el tipo, la fecha o la oficina, o ya fue enviado.");
    }
    return vincular(existente.getId(), body.expedienteIds());
  }

  @Transactional
  public OficioItem crear(CrearOficio body) {
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    if (body == null) {
      throw ApiException.badRequest("Faltan los datos del oficio.");
    }
    String t = tipo(body.tipo());
    int a = body.anio() == null ? LocalDate.now(zona).getYear() : body.anio();
    if (a < 2000 || a > 2100) {
      throw ApiException.badRequest("Año inválido.");
    }
    String oficina = null;
    if (!blank(body.oficinaCodigo())) {
      oficina = body.oficinaCodigo().trim().toUpperCase(Locale.ROOT);
      if (oficinas.findByTenantIdAndCodigo(tenantId, oficina).isEmpty()) {
        throw ApiException.badRequest("La oficina " + oficina + " no existe.");
      }
    }
    String siglas = parametro(tenantId, PARAM_SIGLAS);
    String entidad = parametro(tenantId, PARAM_ENTIDAD);
    int secuencial = oficios.reservar(tenantId, t, a, valor(oficios.maximoSecuencial(tenantId, t, a)));
    CoactivaOficioNumero n = new CoactivaOficioNumero(secuencial, a, siglas, t, entidad);
    CoactivaOficio oficio = CoactivaOficio.create(tenantId, n, null, CoactivaOficio.LEXIA, principal.userId());
    String nombreOficina = oficina == null ? null : oficinas.findByTenantIdAndCodigo(tenantId, oficina).get().getNombre();
    oficio.datosNuevos(oficina, nombreOficina, body.objetivo(), body.entidadDestino(), body.fechaProvidencia(), body.fechaOficio());
    oficios.saveAndFlush(oficio);
    if (body.expedienteIds() != null && !body.expedienteIds().isEmpty()) {
      return vincular(oficio.getId(), body.expedienteIds());
    }
    return items(tenantId, List.of(oficio)).get(0);
  }

  /**
   * Alta completa desde el expediente: número automático o especial (mismas reglas que registrarManual),
   * todos los campos de la ficha y las líneas de embargo. Todo es opcional salvo el tipo.
   */
  @Transactional
  public OficioItem crearCompleto(NuevoOficio body) {
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    if (body == null) {
      throw ApiException.badRequest("Faltan los datos del oficio.");
    }
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    OficioItem base =
        registrarManual(
            new RegistrarOficio(
                body.tipo(), body.anio(), body.numeroManual(), body.oficinaCodigo(), body.objetivo(), body.entidadDestino(),
                body.fechaProvidencia(), body.fechaOficio(), body.expedienteIds(), body.nroTramite(), body.fechaEnvio(),
                body.respuestaNumero(), body.respuestaFecha()));
    CoactivaOficio oficio = exigir(tenantId, base.id());
    oficio.datosCompletos(
        body.proceso(), body.coactivado(), body.provincia(), body.sucursal(), body.nroTramite(), body.fechaEnvio(),
        body.respuestaNumero(), body.respuestaFecha(), principal.userId());
    oficios.save(oficio);
    if (body.lineas() != null) {
      guardarLineas(tenantId, oficio.getId(), body.lineas());
    }
    return items(tenantId, List.of(oficio)).get(0);
  }

  /**
   * Edita un oficio ya registrado desde el expediente. El tipo no cambia. El número solo se corrige si viene uno
   * distinto (con las mismas validaciones del alta). Las líneas, si vienen, reemplazan a las anteriores.
   */
  @Transactional
  public OficioItem editarCompleto(UUID id, EditarOficioCompleto body) {
    authorization.requirePermission(CoactivaPermisos.ESCRIBIR);
    if (body == null) {
      throw ApiException.badRequest("Faltan los datos del oficio.");
    }
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    CoactivaOficio oficio = exigir(tenantId, id);
    String nuevo = blank(body.numeroManual()) ? null : body.numeroManual().trim();
    if (nuevo != null && !CoactivaOficioNumero.normalizar(nuevo).equals(oficio.getNumeroNormalizado())) {
      CoactivaOficioNumero n =
          CoactivaOficioNumero.leer(nuevo)
              .orElseThrow(() -> ApiException.badRequest("El número debe tener la forma NNNN-AAAA-SIGLAS-TIPO-ENTIDAD."));
      if (!oficio.getTipo().equals(n.tipo())) {
        throw ApiException.badRequest("El número no corresponde al tipo " + oficio.getTipo() + ".");
      }
      boolean mismoLugar = Integer.valueOf(n.anio()).equals(oficio.getAnio()) && Integer.valueOf(n.secuencial()).equals(oficio.getSecuencial());
      if ((!mismoLugar && oficios.existsByTenantIdAndTipoAndAnioAndSecuencialAndOrigenNotAndDeletedAtIsNull(
              tenantId, oficio.getTipo(), n.anio(), n.secuencial(), CoactivaOficio.IMPORTADO))
          || oficios.existsByTenantIdAndNumeroNormalizadoAndDeletedAtIsNull(tenantId, CoactivaOficioNumero.normalizar(nuevo))) {
        throw ApiException.conflict("Ya existe un oficio con el número " + nuevo + ".");
      }
      oficio.cambiarNumero(n, nuevo, principal.userId());
    }
    String oficina = null;
    String nombreOficina = null;
    if (!blank(body.oficinaCodigo())) {
      oficina = body.oficinaCodigo().trim().toUpperCase(Locale.ROOT);
      var encontrada = oficinas.findByTenantIdAndCodigo(tenantId, oficina);
      if (encontrada.isEmpty()) {
        throw ApiException.badRequest("La oficina " + oficina + " no existe.");
      }
      nombreOficina = encontrada.get().getNombre();
    }
    oficio.datosNuevos(oficina, nombreOficina, body.objetivo(), body.entidadDestino(), body.fechaProvidencia(), body.fechaOficio());
    oficio.datosCompletos(
        body.proceso(), body.coactivado(), body.provincia(), body.sucursal(), body.nroTramite(), body.fechaEnvio(),
        body.respuestaNumero(), body.respuestaFecha(), principal.userId());
    oficios.save(oficio);
    if (body.lineas() != null) {
      lineas.deleteByTenantIdAndOficioId(tenantId, id);
      guardarLineas(tenantId, id, body.lineas());
    }
    return items(tenantId, List.of(oficio)).get(0);
  }

  /** Guarda las líneas de embargo que tengan algún dato; las vacías se descartan. */
  private void guardarLineas(UUID tenantId, UUID oficioId, List<LineaNueva> entrada) {
    List<CoactivaOficioEmbargo> nuevas = new ArrayList<>();
    int orden = 1;
    for (LineaNueva l : entrada) {
      if (l == null || (l.monto() == null && blank(l.entidadFinanciera()) && blank(l.oficioBanco()) && blank(l.cuentas())
          && blank(l.nroTramite()) && l.fechaEnvio() == null && l.transferido() == null && blank(l.gestion()))) {
        continue;
      }
      nuevas.add(CoactivaOficioEmbargo.nueva(
          tenantId, oficioId, orden++, l.monto(), l.entidadFinanciera(), l.oficioBanco(), l.cuentas(),
          l.nroTramite(), l.fechaEnvio(), l.transferido(), l.gestion()));
    }
    lineas.saveAll(nuevas);
  }

  // ---------------------------------------------------------------------------------------------

  private List<OficioItem> items(UUID tenantId, List<CoactivaOficio> lista) {
    if (lista.isEmpty()) {
      return List.of();
    }
    List<UUID> ids = lista.stream().map(CoactivaOficio::getId).toList();
    Map<UUID, List<CoactivaOficioExpediente>> porOficio =
        vinculos.findByTenantIdAndOficioIdIn(tenantId, ids).stream()
            .collect(Collectors.groupingBy(CoactivaOficioExpediente::getOficioId));
    Set<UUID> expIds = new LinkedHashSet<>();
    porOficio.values().forEach(l -> l.forEach(v -> expIds.add(v.getExpedienteId())));
    Map<UUID, CoactivaExpediente> exps =
        expIds.isEmpty()
            ? Map.of()
            : expedientes.findByTenantIdAndIdInAndDeletedAtIsNull(tenantId, expIds).stream()
                .collect(Collectors.toMap(CoactivaExpediente::getId, Function.identity()));
    Map<UUID, List<CoactivaOficioEmbargo>> lineasPorOficio =
        lineas.findByTenantIdAndOficioIdInOrderByOrdenAsc(tenantId, ids).stream()
            .collect(Collectors.groupingBy(CoactivaOficioEmbargo::getOficioId));
    List<OficioItem> items = new ArrayList<>();
    for (CoactivaOficio o : lista) {
      List<JuicioItem> juicios =
          porOficio.getOrDefault(o.getId(), List.of()).stream()
              .filter(v -> exps.containsKey(v.getExpedienteId()))
              .map(v -> {
                CoactivaExpediente e = exps.get(v.getExpedienteId());
                return new JuicioItem(e.getId(), e.getNroJuicio(), e.getOficinaCodigo(), v.getEstado(), v.getMotivo());
              })
              .sorted(Comparator.comparing(JuicioItem::estado).reversed().thenComparing(JuicioItem::juicio))
              .toList();
      List<LineaItem> ls =
          lineasPorOficio.getOrDefault(o.getId(), List.of()).stream()
              .map(l -> new LineaItem(
                  l.getId(), l.getOrden(), l.getMonto(), l.getEntidadFinanciera(), l.getOficioBanco(), l.getCuentas(),
                  l.getNroTramite(), l.getFechaEnvio(), l.getTransferido(), l.getGestion()))
              .toList();
      items.add(
          new OficioItem(
              o.getId(), o.getTipo(), o.getAnio(), o.getSecuencial(), o.getNumero(), o.getOrigen(), o.getPestanaOrigen(),
              o.getSucursalTexto(), o.getOficinaCodigo(), o.getProvincia(), o.getObjetivo(), o.getEntidadDestino(),
              o.getProcesoTexto(), o.getFechaProvidencia(), o.getParte(), o.getCoactivado(), o.getFechaOficio(),
              o.getFechaEnvio(), o.getNroTramite(), o.getRespuestaNumero(), o.getRespuestaFecha(), o.isRevision(),
              o.motivos(), o.isEditadoEnLexia(), o.getActualizadoAt(), juicios, ls, o.getFojaInicio(), o.getFojaFin()));
    }
    return items;
  }

  private CoactivaOficio exigir(UUID tenantId, UUID id) {
    return oficios
        .findByIdAndTenantIdAndDeletedAtIsNull(id, tenantId)
        .orElseThrow(() -> ApiException.notFound("Oficio no encontrado."));
  }

  private void exigirExpediente(UUID tenantId, UUID expedienteId) {
    if (expedientes.findByIdAndTenantIdAndDeletedAtIsNull(expedienteId, tenantId).isEmpty()) {
      throw ApiException.notFound("Expediente no encontrado.");
    }
  }

  private String numero(UUID tenantId, int secuencial, int anio, String tipo) {
    return CoactivaOficioNumero.formatear(secuencial, anio, parametro(tenantId, PARAM_SIGLAS), tipo, parametro(tenantId, PARAM_ENTIDAD));
  }

  private String parametro(UUID tenantId, String clave) {
    return parametros
        .findByTenantIdAndParamKey(tenantId, clave)
        .map(TenantParameter::getParamValue)
        .map(String::trim)
        .filter(v -> !v.isEmpty())
        .orElseThrow(() -> ApiException.conflict("Falta configurar «%s» del estudio para numerar oficios.".formatted(clave)));
  }

  static Collection<String> tipos(String tipo) {
    if (blank(tipo)) {
      return CoactivaOficio.TIPOS;
    }
    String t = tipo.trim().toUpperCase(Locale.ROOT);
    if ("TRANSITO".equals(t)) {
      return CoactivaOficio.TRANSITO;
    }
    return List.of(tipo(t));
  }

  static String tipo(String tipo) {
    String t = tipo == null ? "" : tipo.trim().toUpperCase(Locale.ROOT);
    if (!CoactivaOficio.TIPOS.contains(t)) {
      throw ApiException.badRequest("Tipo de oficio inválido: " + t);
    }
    return t;
  }

  private static int valor(Integer n) {
    return n == null ? 0 : n;
  }

  private static boolean blank(String s) {
    return s == null || s.isBlank();
  }
}
