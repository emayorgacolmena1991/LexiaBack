package com.lexia.api.modules.expedientes.coactivas.reportes;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.CoactivaPermisos;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficina;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizExcel.Fila;
import com.lexia.api.modules.identity.AppUser;
import com.lexia.api.modules.identity.AppUserRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * El informe mensual del estudio: uno por mes, que se arma agregando oficina por oficina. Cada oficina
 * guarda la foto de sus filas al cierre del mes; entregado, el informe ya no cambia.
 */
@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaInformeMensualService {

  public record OficinaItem(
      String codigo,
      String nombre,
      int total,
      int sinEtapa,
      String agregadoPor,
      Instant agregadoAt,
      String actualizadoPor,
      Instant actualizadoAt) {}

  public record InformeItem(
      UUID id,
      String periodo,
      String estado,
      String creadoPor,
      Instant creadoAt,
      String entregadoPor,
      Instant entregadoAt,
      List<OficinaItem> oficinas) {}

  /** {@code informe} null = ese mes todavía no tiene informe. */
  public record InformeDelMes(String periodo, InformeItem informe) {}

  public record CrearInforme(YearMonth periodo) {}

  private final AuthorizationService authorization;
  private final CoactivaInformeMensualRepository informes;
  private final CoactivaInformeOficinaRepository oficinas;
  private final CoactivaMatrizService matriz;
  private final AppUserRepository usuarios;

  public CoactivaInformeMensualService(
      AuthorizationService authorization,
      CoactivaInformeMensualRepository informes,
      CoactivaInformeOficinaRepository oficinas,
      CoactivaMatrizService matriz,
      AppUserRepository usuarios) {
    this.authorization = authorization;
    this.informes = informes;
    this.oficinas = oficinas;
    this.matriz = matriz;
    this.usuarios = usuarios;
  }

  @Transactional(readOnly = true)
  public InformeDelMes delMes(YearMonth pedido) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    YearMonth periodo = matriz.periodo(pedido);
    return new InformeDelMes(
        periodo.toString(),
        informes.findByTenantIdAndPeriodo(tenantId, periodo.toString()).map(i -> item(tenantId, i)).orElse(null));
  }

  @Transactional
  public InformeItem crear(CrearInforme pedido) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    AuthPrincipal yo = AuthContext.require();
    YearMonth periodo = matriz.periodo(pedido == null ? null : pedido.periodo());
    if (informes.findByTenantIdAndPeriodo(yo.tenantId(), periodo.toString()).isPresent()) {
      throw ApiException.conflict("Ya existe el informe de " + periodo + ".");
    }
    CoactivaInformeMensual informe =
        informes.saveAndFlush(CoactivaInformeMensual.create(yo.tenantId(), periodo, yo.userId()));
    return item(yo.tenantId(), informe);
  }

  /** Agrega la oficina con la foto de sus filas; si ya estaba, la actualiza. */
  @Transactional
  public InformeItem guardarOficina(UUID informeId, String oficina) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    AuthPrincipal yo = AuthContext.require();
    CoactivaInformeMensual informe = editable(yo.tenantId(), informeId);
    Map<String, CoactivaOficina> catalogo = matriz.oficinasDe(yo.tenantId());
    String codigo = CoactivaMatrizService.oficinasElegidas(List.of(oficina), catalogo).stream()
        .findFirst()
        .orElseThrow(() -> ApiException.badRequest("Indica la oficina."));
    List<Fila> filas = matriz.filasParaInforme(yo.tenantId(), codigo, YearMonth.parse(informe.getPeriodo()));
    String json = CoactivaInformeFoto.escribir(filas);
    int sinEtapa = (int) filas.stream().filter(f -> f.etapa() == null).count();
    CoactivaInformeOficina fila =
        oficinas
            .findByTenantIdAndInformeIdAndOficinaCodigo(yo.tenantId(), informe.getId(), codigo)
            .map(
                existente -> {
                  existente.actualizar(json, filas.size(), sinEtapa, yo.userId());
                  return existente;
                })
            .orElseGet(
                () ->
                    CoactivaInformeOficina.create(
                        yo.tenantId(), informe.getId(), codigo, json, filas.size(), sinEtapa, yo.userId()));
    oficinas.saveAndFlush(fila);
    return item(yo.tenantId(), informe);
  }

  @Transactional
  public InformeItem quitarOficina(UUID informeId, String oficina) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    CoactivaInformeMensual informe = editable(tenantId, informeId);
    String codigo = oficina == null ? "" : oficina.trim().toUpperCase(java.util.Locale.ROOT);
    CoactivaInformeOficina fila =
        oficinas
            .findByTenantIdAndInformeIdAndOficinaCodigo(tenantId, informe.getId(), codigo)
            .orElseThrow(() -> ApiException.notFound("La oficina no está en el informe."));
    oficinas.delete(fila);
    oficinas.flush();
    return item(tenantId, informe);
  }

  @Transactional
  public InformeItem entregar(UUID informeId) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    AuthPrincipal yo = AuthContext.require();
    CoactivaInformeMensual informe = editable(yo.tenantId(), informeId);
    if (oficinas.findByTenantIdAndInformeId(yo.tenantId(), informe.getId()).isEmpty()) {
      throw ApiException.badRequest("Agrega al menos una oficina antes de entregar el informe.");
    }
    informe.entregar(yo.userId());
    informes.saveAndFlush(informe);
    return item(yo.tenantId(), informe);
  }

  private CoactivaInformeMensual editable(UUID tenantId, UUID informeId) {
    CoactivaInformeMensual informe =
        informes
            .findByIdAndTenantId(informeId, tenantId)
            .orElseThrow(() -> ApiException.notFound("Informe no encontrado."));
    if (informe.entregado()) {
      throw ApiException.conflict("El informe de " + informe.getPeriodo() + " ya fue entregado y no se puede cambiar.");
    }
    return informe;
  }

  private InformeItem item(UUID tenantId, CoactivaInformeMensual informe) {
    List<CoactivaInformeOficina> filas = oficinas.findByTenantIdAndInformeId(tenantId, informe.getId());
    Map<String, CoactivaOficina> catalogo = matriz.oficinasDe(tenantId);
    List<String> orden = new ArrayList<>(catalogo.keySet());
    List<UUID> ids =
        Stream.concat(
                Stream.of(informe.getCreadoPor(), informe.getEntregadoPor()),
                filas.stream().flatMap(f -> Stream.of(f.getAgregadoPor(), f.getActualizadoPor())))
            .filter(Objects::nonNull)
            .distinct()
            .toList();
    Map<UUID, String> nombres =
        ids.isEmpty()
            ? Map.of()
            : usuarios.findAllById(ids).stream().filter(u -> u.getDisplayName() != null).collect(Collectors.toMap(AppUser::getId, AppUser::getDisplayName));
    List<OficinaItem> lista =
        filas.stream()
            .sorted(Comparator.comparingInt(f -> {
              int i = orden.indexOf(f.getOficinaCodigo());
              return i < 0 ? Integer.MAX_VALUE : i;
            }))
            .map(
                f ->
                    new OficinaItem(
                        f.getOficinaCodigo(),
                        catalogo.containsKey(f.getOficinaCodigo())
                            ? catalogo.get(f.getOficinaCodigo()).getNombre()
                            : f.getOficinaCodigo(),
                        f.getTotal(),
                        f.getSinEtapa(),
                        nombres.get(f.getAgregadoPor()),
                        f.getAgregadoAt(),
                        nombres.get(f.getActualizadoPor()),
                        f.getActualizadoAt()))
            .toList();
    return new InformeItem(
        informe.getId(),
        informe.getPeriodo(),
        informe.getEstado(),
        nombres.get(informe.getCreadoPor()),
        informe.getCreadoAt(),
        nombres.get(informe.getEntregadoPor()),
        informe.getEntregadoAt(),
        lista);
  }
}
