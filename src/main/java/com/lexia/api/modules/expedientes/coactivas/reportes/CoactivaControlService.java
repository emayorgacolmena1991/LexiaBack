package com.lexia.api.modules.expedientes.coactivas.reportes;

import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.expedientes.coactivas.CoactivaPermisos;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaMedida;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaMedidaRepository;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegado;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegadoService;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficina;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficinaRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaBandejaService;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaNotificacion;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaNotificacionRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipante;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipanteRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaSemaforoService;
import com.lexia.api.modules.expedientes.coactivas.ingesta.CoactivaActa;
import com.lexia.api.modules.expedientes.coactivas.ingesta.CoactivaActaRepository;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaControlExcel.Fila;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaControlExcel.Hoja;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizService.Descarga;
import com.lexia.api.modules.identity.AuthorizationService;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Control de juicios por unidad coactiva, con el formato de trabajo de las abogadas. */
@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaControlService {

  static final String SIN_UEC = "SIN UEC";
  private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd-MM-yyyy");

  private final AuthorizationService authorization;
  private final CoactivaExpedienteRepository expedientes;
  private final CoactivaParticipanteRepository participantes;
  private final CoactivaNotificacionRepository notificaciones;
  private final CoactivaMedidaRepository medidas;
  private final CoactivaOficinaRepository oficinas;
  private final CoactivaDelegadoService delegados;
  private final CoactivaActaRepository actas;
  private final CoactivaSemaforoService semaforo;
  private final ZoneId zona;

  public CoactivaControlService(
      AuthorizationService authorization,
      CoactivaExpedienteRepository expedientes,
      CoactivaParticipanteRepository participantes,
      CoactivaNotificacionRepository notificaciones,
      CoactivaMedidaRepository medidas,
      CoactivaOficinaRepository oficinas,
      CoactivaDelegadoService delegados,
      CoactivaActaRepository actas,
      CoactivaSemaforoService semaforo,
      @Value("${lexia.coactivas.plantillas.zona-horaria:America/Guayaquil}") String zonaHoraria) {
    this.authorization = authorization;
    this.expedientes = expedientes;
    this.participantes = participantes;
    this.notificaciones = notificaciones;
    this.medidas = medidas;
    this.oficinas = oficinas;
    this.delegados = delegados;
    this.actas = actas;
    this.semaforo = semaforo;
    this.zona = ZoneId.of(zonaHoraria);
  }

  public record ControlFila(
      int item,
      String uec,
      String sucursal,
      String juicio,
      String coactivado,
      String notOpiCoactivado,
      String medidas,
      String accion,
      String observaciones) {}

  public record ConteoUec(String uec, long total) {}

  public record ControlVista(long total, List<ConteoUec> porUec, List<ControlFila> filas, boolean recortada) {}

  @Transactional(readOnly = true)
  public Descarga descargar(List<String> codigosOficina, UUID delegadoId) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    Map<String, CoactivaOficina> catalogo = catalogo(tenantId);
    Set<String> elegidas = CoactivaMatrizService.oficinasElegidas(codigosOficina, catalogo);
    List<Hoja> hojas = construir(tenantId, elegidas, catalogo, delegadoId);
    String oficina = elegidas.size() == 1 ? catalogo.get(elegidas.iterator().next()).getNombre() : null;
    try (InputStream plantilla = new ClassPathResource(CoactivaControlExcel.PLANTILLA).getInputStream()) {
      byte[] bytes = CoactivaControlExcel.generar(plantilla, hojas);
      return new Descarga(CoactivaMatrizService.nombreArchivo("CONTROL_JUICIOS", oficina, YearMonth.now(zona)), bytes);
    } catch (IOException ex) {
      throw new UncheckedIOException("No se pudo generar el control de juicios", ex);
    }
  }

  @Transactional(readOnly = true)
  public ControlVista vista(List<String> codigosOficina, UUID delegadoId) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    Map<String, CoactivaOficina> catalogo = catalogo(tenantId);
    List<Hoja> hojas =
        construir(tenantId, CoactivaMatrizService.oficinasElegidas(codigosOficina, catalogo), catalogo, delegadoId);
    List<ControlFila> filas = new ArrayList<>();
    long total = 0;
    for (Hoja h : hojas) {
      total += h.filas().size();
      for (Fila f : h.filas()) {
        if (filas.size() < CoactivaMatrizService.MAX_VISTA) {
          filas.add(
              new ControlFila(
                  f.item(), h.uec(), f.sucursal(), f.juicio(), f.coactivado(), f.notOpiCoactivado(), f.medidas(),
                  f.accion(), f.observaciones()));
        }
      }
    }
    List<ConteoUec> porUec = hojas.stream().map(h -> new ConteoUec(h.uec(), h.filas().size())).toList();
    return new ControlVista(total, porUec, filas, total > filas.size());
  }

  /** Una hoja por unidad coactiva (alfabético; sin UEC al final), juicios ordenados por sucursal y número. */
  private List<Hoja> construir(
      UUID tenantId, Set<String> elegidas, Map<String, CoactivaOficina> catalogo, UUID delegadoId) {
    CoactivaBandejaService.Filtro filtro =
        new CoactivaBandejaService.Filtro(null, delegadoId, null, null, null, null, null);
    Specification<CoactivaExpediente> spec = CoactivaBandejaService.specification(tenantId, filtro);
    if (!elegidas.isEmpty()) {
      spec = spec.and((root, query, cb) -> root.get("oficinaCodigo").in(elegidas));
    }
    List<CoactivaExpediente> lista =
        expedientes.findAll(spec, Sort.by(Sort.Direction.ASC, "oficinaCodigo", "nroJuicio"));
    List<UUID> ids = lista.stream().map(CoactivaExpediente::getId).toList();
    if (ids.isEmpty()) {
      return List.of();
    }
    Map<UUID, List<CoactivaParticipante>> personas =
        participantes.findByTenantIdAndExpedienteIdInAndDeletedAtIsNull(tenantId, ids).stream()
            .collect(Collectors.groupingBy(CoactivaParticipante::getExpedienteId));
    Map<UUID, List<CoactivaNotificacion>> notifs =
        notificaciones.findByTenantIdAndExpedienteIdInAndDeletedAtIsNullOrderByFechaAscCreatedAtAsc(tenantId, ids).stream()
            .collect(Collectors.groupingBy(CoactivaNotificacion::getExpedienteId));
    Map<UUID, List<CoactivaMedida>> medidasPorExp =
        medidas.findByTenantIdAndExpedienteIdIn(tenantId, ids).stream()
            .collect(Collectors.groupingBy(CoactivaMedida::getExpedienteId));
    Map<UUID, CoactivaDelegado> delegadosPorId =
        delegados.porIds(
            tenantId, lista.stream().map(CoactivaExpediente::getDelegadoId).filter(Objects::nonNull).distinct().toList());
    Map<UUID, String> uecPorActa =
        actas
            .findAllById(
                lista.stream().map(CoactivaExpediente::getActaEntregaId).filter(Objects::nonNull).distinct().toList())
            .stream()
            .filter(a -> a.getUecNombre() != null && !a.getUecNombre().isBlank())
            .collect(Collectors.toMap(CoactivaActa::getId, CoactivaActa::getUecNombre));

    Map<String, List<CoactivaExpediente>> porUec =
        new TreeMap<>(Comparator.comparing((String u) -> SIN_UEC.equals(u)).thenComparing(Comparator.naturalOrder()));
    for (CoactivaExpediente e : lista) {
      String uec = e.getActaEntregaId() == null ? null : uecPorActa.get(e.getActaEntregaId());
      String clave = uec == null ? SIN_UEC : uec.trim().toUpperCase(Locale.ROOT);
      porUec.computeIfAbsent(clave, k -> new ArrayList<>()).add(e);
    }

    List<Hoja> hojas = new ArrayList<>();
    for (Map.Entry<String, List<CoactivaExpediente>> grupo : porUec.entrySet()) {
      List<Fila> filas = new ArrayList<>();
      for (CoactivaExpediente e : grupo.getValue()) {
        List<CoactivaParticipante> gente = personas.getOrDefault(e.getId(), List.of());
        List<CoactivaNotificacion> notificacionesExp = notifs.getOrDefault(e.getId(), List.of());
        CoactivaParticipante deudor = primero(gente, CoactivaParticipante.DEUDOR, 0);
        CoactivaParticipante codeudor = primero(gente, "CODEUDOR", 0);
        CoactivaParticipante garante1 = primero(gente, "GARANTE", 0);
        CoactivaParticipante garante2 = primero(gente, "GARANTE", 1);
        CoactivaDelegado delegado = e.getDelegadoId() == null ? null : delegadosPorId.get(e.getDelegadoId());
        String accion = semaforo.evaluar(e, gente, notificacionesExp, delegado).siguienteAccion();
        filas.add(
            new Fila(
                filas.size() + 1,
                CoactivaMatrizService.nombreOficina(e.getOficinaCodigo(), catalogo),
                e.getNroOperacion(),
                e.getNroJuicio(),
                nombre(deudor),
                cedula(deudor),
                nombre(codeudor),
                cedula(codeudor),
                nombre(garante1),
                cedula(garante1),
                nombre(garante2),
                cedula(garante2),
                e.getMontoOriginal(),
                notificacion(notificacionesExp, deudor, "RPV"),
                notificacion(notificacionesExp, codeudor, "RPV"),
                notificacion(notificacionesExp, garante1, "RPV"),
                notificacion(notificacionesExp, garante2, "RPV"),
                notificacion(notificacionesExp, deudor, "OPI"),
                notificacion(notificacionesExp, codeudor, "OPI"),
                notificacion(notificacionesExp, garante1, "OPI"),
                notificacion(notificacionesExp, garante2, "OPI"),
                medidas(medidasPorExp.getOrDefault(e.getId(), List.of())),
                correos(gente),
                e.getObservaciones(),
                e.isConvenioUsado() ? "CONVENIO DE PAGO" : null,
                accion,
                e.getFechaUltimaActuacion()));
      }
      hojas.add(new Hoja(grupo.getKey(), filas));
    }
    return hojas;
  }

  private Map<String, CoactivaOficina> catalogo(UUID tenantId) {
    Map<String, CoactivaOficina> mapa = new LinkedHashMap<>();
    for (CoactivaOficina o : oficinas.findByTenantIdOrderBySortOrderAscNombreAsc(tenantId)) {
      mapa.put(o.getCodigo(), o);
    }
    return mapa;
  }

  /** El n-ésimo participante (por orden) con ese rol. */
  static CoactivaParticipante primero(List<CoactivaParticipante> gente, String rol, int indice) {
    List<CoactivaParticipante> conRol =
        gente.stream()
            .filter(p -> rol.equals(p.getRol()))
            .sorted(Comparator.comparingInt(CoactivaParticipante::getOrden))
            .toList();
    return indice < conRol.size() ? conRol.get(indice) : null;
  }

  /**
   * Fechas de notificación de un acto a una persona, como las escriben las abogadas:
   * {@code 14-07-2026 / 20-07-2026}, {@code 04-02-2022 (PERSONA)}, {@code (CORREO)}; las no válidas
   * quedan marcadas.
   */
  static String notificacion(List<CoactivaNotificacion> lista, CoactivaParticipante persona, String acto) {
    if (persona == null) {
      return null;
    }
    String texto =
        lista.stream()
            .filter(n -> acto.equals(n.getActo()) && persona.getId().equals(n.getParticipanteId()))
            .map(
                n -> {
                  String fecha = n.getFecha() == null ? "SIN FECHA" : DIA.format(n.getFecha());
                  String medio =
                      switch (n.getMedio() == null ? "" : n.getMedio()) {
                        case "PERSONAL" -> " (PERSONA)";
                        case "CORREO" -> " (CORREO)";
                        default -> "";
                      };
                  return fecha + medio + (n.isValida() ? "" : " (NO VÁLIDA)");
                })
            .collect(Collectors.joining(" / "));
    return texto.isEmpty() ? null : texto;
  }

  /** «MEDIDAS CAUTELARES 2024» si hay alguna vigente; «LEVANTAMIENTO DE MEDIDAS» si ya no queda ninguna. */
  static String medidas(List<CoactivaMedida> lista) {
    if (lista.isEmpty()) {
      return null;
    }
    List<CoactivaMedida> vigentes = lista.stream().filter(m -> "VIGENTE".equals(m.getEstado())).toList();
    if (vigentes.isEmpty()) {
      return "LEVANTAMIENTO DE MEDIDAS";
    }
    return vigentes.stream()
        .map(CoactivaMedida::getFecha)
        .filter(Objects::nonNull)
        .min(LocalDate::compareTo)
        .map(f -> "MEDIDAS CAUTELARES " + f.getYear())
        .orElse("MEDIDAS CAUTELARES");
  }

  /** «DEUDOR: a@b.com - GARANTE: c@d.com», como en la columna de correos de COBIS. */
  static String correos(List<CoactivaParticipante> gente) {
    String texto =
        gente.stream()
            .sorted(
                Comparator.comparing((CoactivaParticipante p) -> !CoactivaParticipante.DEUDOR.equals(p.getRol()))
                    .thenComparing(CoactivaParticipante::getRol)
                    .thenComparingInt(CoactivaParticipante::getOrden))
            .filter(p -> p.getEmails() != null && !p.getEmails().isBlank())
            .map(p -> p.getRol() + ": " + p.getEmails().replace(",", ", "))
            .collect(Collectors.joining(" - "));
    return texto.isEmpty() ? null : texto;
  }

  private static String nombre(CoactivaParticipante p) {
    return p == null ? null : p.getNombreCompleto();
  }

  private static String cedula(CoactivaParticipante p) {
    return p == null ? null : p.getIdentificacion();
  }
}
