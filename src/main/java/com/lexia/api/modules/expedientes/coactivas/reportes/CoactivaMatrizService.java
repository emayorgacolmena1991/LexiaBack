package com.lexia.api.modules.expedientes.coactivas.reportes;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.expedientes.coactivas.CoactivaPermisos;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaMedida;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaMedidaRepository;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegado;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegadoService;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficina;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficinaRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaBandejaService;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaEtapaHistorial;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaEtapaHistorialRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaNotificacion;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaNotificacionRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipante;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipanteRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaSemaforoService;
import com.lexia.api.modules.expedientes.coactivas.ingesta.CoactivaActa;
import com.lexia.api.modules.expedientes.coactivas.ingesta.CoactivaActaRepository;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioInforme;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizExcel.Fila;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizExcel.Interviniente;
import com.lexia.api.modules.expedientes.coactivas.CoactivaFechaTexto;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisis;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisisRepository;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnostico;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnosticoParser;
import com.lexia.api.modules.identity.AppUser;
import com.lexia.api.modules.identity.AppUserRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.tenancy.TenantRepository;
import com.lexia.api.modules.tenancy.Tenant;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Matriz descargable por agencia con el formato del informe mensual de Banecuador. */
@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaMatrizService {

  private static final DateTimeFormatter DIA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

  private final AuthorizationService authorization;
  private final CoactivaExpedienteRepository expedientes;
  private final CoactivaParticipanteRepository participantes;
  private final CoactivaNotificacionRepository notificaciones;
  private final CoactivaEtapaHistorialRepository historial;
  private final CoactivaMedidaRepository medidas;
  private final CoactivaOficinaRepository oficinas;
  private final CoactivaDelegadoService delegados;
  private final CoactivaActaRepository actas;
  private final CoactivaSemaforoService semaforo;
  private final TenantRepository tenants;
  private final CoactivaAnalisisRepository analisis;
  private final CoactivaDiagnosticoParser parser;
  private final AppUserRepository usuarios;
  private final CoactivaInformeMensualRepository informes;
  private final CoactivaInformeOficinaRepository informeOficinas;
  private final CoactivaOficioInforme oficiosInforme;
  private final ZoneId zona;

  public CoactivaMatrizService(
      AuthorizationService authorization,
      CoactivaExpedienteRepository expedientes,
      CoactivaParticipanteRepository participantes,
      CoactivaNotificacionRepository notificaciones,
      CoactivaEtapaHistorialRepository historial,
      CoactivaMedidaRepository medidas,
      CoactivaOficinaRepository oficinas,
      CoactivaDelegadoService delegados,
      CoactivaActaRepository actas,
      CoactivaSemaforoService semaforo,
      TenantRepository tenants,
      CoactivaAnalisisRepository analisis,
      CoactivaDiagnosticoParser parser,
      AppUserRepository usuarios,
      CoactivaInformeMensualRepository informes,
      CoactivaInformeOficinaRepository informeOficinas,
      CoactivaOficioInforme oficiosInforme,
      @Value("${lexia.coactivas.plantillas.zona-horaria:America/Guayaquil}") String zonaHoraria) {
    this.authorization = authorization;
    this.expedientes = expedientes;
    this.participantes = participantes;
    this.notificaciones = notificaciones;
    this.historial = historial;
    this.medidas = medidas;
    this.oficinas = oficinas;
    this.delegados = delegados;
    this.actas = actas;
    this.semaforo = semaforo;
    this.tenants = tenants;
    this.analisis = analisis;
    this.parser = parser;
    this.usuarios = usuarios;
    this.informes = informes;
    this.informeOficinas = informeOficinas;
    this.oficiosInforme = oficiosInforme;
    this.zona = ZoneId.of(zonaHoraria);
  }

  public record Descarga(String nombre, byte[] bytes) {}

  /** Fila resumida para la vista previa: las columnas principales de BASE GENERAL. */
  public record VistaFila(
      String operacion,
      Object zonal,
      String oficina,
      String uec,
      String cliente,
      String delegado,
      String sae,
      String juicio,
      String etapa,
      LocalDate ultimaActuacion,
      Object autoPago,
      Object fechaConvenio,
      Object resolucionConvenio,
      Object cuotasConvenio,
      String etapaAnterior,
      LocalDate fechaCambioEtapa,
      Map<String, String> origen) {}

  /** De dónde sale el valor de una celda: la base de datos o el análisis de IA sin confirmar. */
  public static final String ORIGEN_BD = "BD";
  public static final String ORIGEN_IA = "IA";

  public record ConteoOficina(String codigo, String nombre, long total) {}

  /** {@code sinEtapaConfirmada}: juicios cuya etapa la abogada aún no confirmó (salen "NO" en K). */
  public record Vista(
      long total, long sinEtapaConfirmada, List<ConteoOficina> porOficina, List<VistaFila> filas, boolean recortada) {}

  /** Máximo de filas que devuelve la vista previa; el Excel lleva todas. */
  static final int MAX_VISTA = 500;

  private record Matriz(List<Fila> filas, List<Interviniente> intervinientes, List<ConteoOficina> porOficina) {}

  @Transactional(readOnly = true)
  public Descarga descargar(CoactivaBandejaService.Filtro filtro, List<String> codigosOficina) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    Map<String, CoactivaOficina> catalogo = catalogo(tenantId);
    Set<String> elegidas = oficinasElegidas(codigosOficina, catalogo);
    Matriz matriz = construir(tenantId, filtro, elegidas, catalogo, null);
    String sufijo = elegidas.size() == 1 ? catalogo.get(elegidas.iterator().next()).getNombre() : null;
    try (InputStream plantilla = new ClassPathResource(CoactivaMatrizExcel.PLANTILLA).getInputStream()) {
      byte[] bytes = CoactivaMatrizExcel.generar(plantilla, matriz.filas(), matriz.intervinientes());
      return new Descarga(nombreArchivo(sufijo, YearMonth.now(zona)), bytes);
    } catch (IOException ex) {
      throw new UncheckedIOException("No se pudo generar la matriz", ex);
    }
  }

  @Transactional(readOnly = true)
  public Vista vista(CoactivaBandejaService.Filtro filtro, List<String> codigosOficina) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    Map<String, CoactivaOficina> catalogo = catalogo(tenantId);
    Matriz matriz = construir(tenantId, filtro, oficinasElegidas(codigosOficina, catalogo), catalogo, null);
    List<VistaFila> filas =
        matriz.filas().stream()
            .limit(MAX_VISTA)
            .map(CoactivaMatrizService::vistaFila)
            .toList();
    long sinEtapa = matriz.filas().stream().filter(f -> f.etapa() == null).count();
    return new Vista(matriz.filas().size(), sinEtapa, matriz.porOficina(), filas, matriz.filas().size() > MAX_VISTA);
  }

  // ---- Informe mensual por oficina: mes, búsqueda y columnas elegidas ----

  /**
   * {@code columnas} vacío = el Excel oficial (43 columnas, cabecera de 3 filas); si no, un Excel
   * simple con esas columnas en ese orden.
   */
  public record InformePedido(YearMonth periodo, String oficina, String q, List<String> columnas, String vista) {

    public InformePedido(YearMonth periodo, String oficina, String q, List<String> columnas) {
      this(periodo, oficina, q, columnas, null);
    }

    /** Con columnas elegidas es un filtro del informe completo: sale solo de lo que está en el informe. */
    boolean filtrado() {
      return columnas != null && !columnas.isEmpty();
    }
  }

  /**
   * La vista previa: el Excel tal como se descarga y cuántos juicios no tienen etapa confirmada.
   * {@code origen}: {@link #ORIGEN_INFORME} si sale de la foto guardada en el informe del mes,
   * {@link #ORIGEN_VIVO} si se calcula ahora (oficina aún no agregada).
   */
  public record InformeVista(
      CoactivaExcelVista.Vista excel,
      int total,
      long sinEtapaConfirmada,
      String origen,
      long conOficios,
      long pendientesOficios) {}

  public static final String ORIGEN_INFORME = "INFORME";
  public static final String ORIGEN_VIVO = "VIVO";

  private record FilasInforme(List<Fila> filas, String origen) {}

  public record ColumnaItem(String clave, String nombre, String bloque, boolean banco) {}

  public List<ColumnaItem> columnasInforme() {
    authorization.requirePermission(CoactivaPermisos.LEER);
    return CoactivaInformeColumnas.catalogo().stream()
        .map(c -> new ColumnaItem(c.clave(), c.nombre(), c.bloque(), c.banco()))
        .toList();
  }

  /**
   * Excel de una oficina: su foto si ya está en el informe del mes; si no, calculado ahora. Sin
   * oficina, un .zip con un Excel por cada oficina agregada al informe.
   */
  @Transactional(readOnly = true)
  public Descarga descargarInforme(InformePedido pedido) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    Map<String, CoactivaOficina> catalogo = catalogo(tenantId);
    YearMonth periodo = periodo(pedido);
    if (pedido.filtrado()) {
      String codigo = codigoPedido(pedido, catalogo);
      List<Fila> filas = filasDelInforme(tenantId, catalogo, codigo, pedido, periodo, true);
      return new Descarga(
          nombreArchivo(prefijoVista(pedido.vista()), codigo == null ? null : catalogo.get(codigo).getNombre(), periodo),
          excelInforme(filas, pedido.columnas()));
    }
    if (pedido.oficina() == null || pedido.oficina().isBlank()) {
      return zip(tenantId, catalogo, pedido, periodo);
    }
    String codigo = oficinasElegidas(List.of(pedido.oficina()), catalogo).iterator().next();
    FilasInforme f = filasDeOficina(tenantId, catalogo, codigo, pedido, periodo);
    return new Descarga(
        nombreArchivo(catalogo.get(codigo).getNombre(), periodo), excelInforme(f.filas(), pedido.columnas()));
  }

  @Transactional(readOnly = true)
  public InformeVista vistaInforme(InformePedido pedido) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    Map<String, CoactivaOficina> catalogo = catalogo(tenantId);
    YearMonth periodo = periodo(pedido);
    String oficina = null;
    String prefijo = "INFORME_MENSUAL";
    FilasInforme f;
    if (pedido.filtrado()) {
      String codigo = codigoPedido(pedido, catalogo);
      oficina = codigo == null ? null : catalogo.get(codigo).getNombre();
      prefijo = prefijoVista(pedido.vista());
      f = new FilasInforme(filasDelInforme(tenantId, catalogo, codigo, pedido, periodo, false), ORIGEN_INFORME);
    } else if (pedido.oficina() == null || pedido.oficina().isBlank()) {
      f = filasDeTodas(tenantId, catalogo, pedido, periodo);
    } else {
      String codigo = oficinasElegidas(List.of(pedido.oficina()), catalogo).iterator().next();
      oficina = catalogo.get(codigo).getNombre();
      f = filasDeOficina(tenantId, catalogo, codigo, pedido, periodo);
    }
    byte[] bytes = excelInforme(f.filas(), pedido.columnas());
    boolean oficial = pedido.columnas() == null || pedido.columnas().isEmpty();
    CoactivaExcelVista.Vista excel =
        CoactivaExcelVista.leer(
            nombreArchivo(prefijo, oficina, periodo), bytes, Map.of(CoactivaMatrizExcel.HOJA, oficial ? 3 : 1), 1);
    long sinEtapa = f.filas().stream().filter(x -> x.etapa() == null).count();
    // Fotos guardadas antes de los oficios: P-AC vacíos hasta pulsar Actualizar en la oficina.
    long pendientes = f.filas().stream().filter(x -> x.oficios() == null).count();
    long conOficios = f.filas().stream().filter(x -> x.oficios() != null && !x.oficios().isEmpty()).count();
    return new InformeVista(excel, f.filas().size(), sinEtapa, f.origen(), conOficios, pendientes);
  }

  private static String codigoPedido(InformePedido pedido, Map<String, CoactivaOficina> catalogo) {
    return pedido.oficina() == null || pedido.oficina().isBlank()
        ? null
        : oficinasElegidas(List.of(pedido.oficina()), catalogo).iterator().next();
  }

  /** {@code INFORME_ETAPAS}, {@code INFORME_OFICIOS}...; sin vista, {@code INFORME_MENSUAL}. */
  static String prefijoVista(String vista) {
    String limpio =
        vista == null
            ? ""
            : vista.trim().toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9]+", "_").replaceAll("^_+|_+$", "");
    if (limpio.length() > 20) {
      limpio = limpio.substring(0, 20);
    }
    return limpio.isEmpty() ? "INFORME_MENSUAL" : "INFORME_" + limpio;
  }

  /**
   * Filas de los filtros del informe (Etapas, Oficios, Mi vista): solo lo que está en el informe del
   * mes; de una oficina o, sin oficina, de todas las agregadas juntas. {@code estricto}: para descargar,
   * avisa si no hay nada; para la vista previa, devuelve vacío.
   */
  private List<Fila> filasDelInforme(
      UUID tenantId,
      Map<String, CoactivaOficina> catalogo,
      String codigo,
      InformePedido pedido,
      YearMonth periodo,
      boolean estricto) {
    Optional<CoactivaInformeMensual> informe = informes.findByTenantIdAndPeriodo(tenantId, periodo.toString());
    if (informe.isEmpty()) {
      if (estricto) throw ApiException.badRequest("Aún no hay informe de " + periodo + ".");
      return List.of();
    }
    if (codigo != null) {
      Optional<CoactivaInformeOficina> foto =
          informeOficinas.findByTenantIdAndInformeIdAndOficinaCodigo(tenantId, informe.get().getId(), codigo);
      if (foto.isEmpty()) {
        if (estricto) throw ApiException.badRequest(catalogo.get(codigo).getNombre() + " no está en el informe.");
        return List.of();
      }
      return buscar(CoactivaInformeFoto.leer(foto.get().getFilas()), pedido.q());
    }
    Map<String, List<Fila>> fotos = fotos(tenantId, informe.get(), catalogo);
    if (fotos.isEmpty() && estricto) {
      throw ApiException.badRequest("El informe de " + periodo + " todavía no tiene oficinas.");
    }
    List<Fila> filas = new ArrayList<>();
    fotos.values().forEach(lista -> filas.addAll(buscar(lista, pedido.q())));
    return filas;
  }

  /** Filas de una oficina al cierre del mes, calculadas ahora: lo que se guarda al agregarla al informe. */
  List<Fila> filasParaInforme(UUID tenantId, String codigo, YearMonth periodo) {
    Map<String, CoactivaOficina> catalogo = catalogo(tenantId);
    return construir(tenantId, filtroInforme(null), Set.of(codigo), catalogo, periodo).filas();
  }

  Map<String, CoactivaOficina> oficinasDe(UUID tenantId) {
    return catalogo(tenantId);
  }

  private FilasInforme filasDeOficina(
      UUID tenantId, Map<String, CoactivaOficina> catalogo, String codigo, InformePedido pedido, YearMonth periodo) {
    Optional<CoactivaInformeOficina> foto =
        informes
            .findByTenantIdAndPeriodo(tenantId, periodo.toString())
            .flatMap(i -> informeOficinas.findByTenantIdAndInformeIdAndOficinaCodigo(tenantId, i.getId(), codigo));
    if (foto.isPresent()) {
      return new FilasInforme(buscar(CoactivaInformeFoto.leer(foto.get().getFilas()), pedido.q()), ORIGEN_INFORME);
    }
    return new FilasInforme(
        construir(tenantId, filtroInforme(pedido), Set.of(codigo), catalogo, periodo).filas(), ORIGEN_VIVO);
  }

  /** Todas: las oficinas agregadas al informe del mes; sin informe, todas calculadas ahora. */
  private FilasInforme filasDeTodas(
      UUID tenantId, Map<String, CoactivaOficina> catalogo, InformePedido pedido, YearMonth periodo) {
    Optional<CoactivaInformeMensual> informe = informes.findByTenantIdAndPeriodo(tenantId, periodo.toString());
    if (informe.isEmpty()) {
      return new FilasInforme(
          construir(tenantId, filtroInforme(pedido), Set.of(), catalogo, periodo).filas(), ORIGEN_VIVO);
    }
    List<Fila> filas = new ArrayList<>();
    fotos(tenantId, informe.get(), catalogo).values().forEach(lista -> filas.addAll(buscar(lista, pedido.q())));
    return new FilasInforme(filas, ORIGEN_INFORME);
  }

  /** Fotos de las oficinas del informe, en el orden del catálogo de oficinas. */
  private Map<String, List<Fila>> fotos(
      UUID tenantId, CoactivaInformeMensual informe, Map<String, CoactivaOficina> catalogo) {
    Map<String, CoactivaInformeOficina> porCodigo = new LinkedHashMap<>();
    informeOficinas.findByTenantIdAndInformeId(tenantId, informe.getId())
        .forEach(o -> porCodigo.put(o.getOficinaCodigo(), o));
    Map<String, List<Fila>> fotos = new LinkedHashMap<>();
    for (String codigo : catalogo.keySet()) {
      CoactivaInformeOficina o = porCodigo.remove(codigo);
      if (o != null) {
        fotos.put(catalogo.get(codigo).getNombre(), CoactivaInformeFoto.leer(o.getFilas()));
      }
    }
    porCodigo.values().forEach(o -> fotos.put(o.getOficinaCodigo(), CoactivaInformeFoto.leer(o.getFilas())));
    return fotos;
  }

  /** Búsqueda sobre la foto: operación, juicio, cliente o delegado (sin tildes ni mayúsculas). */
  static List<Fila> buscar(List<Fila> filas, String q) {
    String buscado = normalizar(q);
    if (buscado.isEmpty()) {
      return filas;
    }
    return filas.stream()
        .filter(
            f ->
                java.util.stream.Stream.of(f.operacion(), f.juicio(), f.cliente(), f.delegado())
                    .anyMatch(v -> normalizar(v).contains(buscado)))
        .toList();
  }

  private static String normalizar(String texto) {
    if (texto == null) {
      return "";
    }
    return java.text.Normalizer.normalize(texto.trim(), java.text.Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "")
        .toLowerCase(java.util.Locale.ROOT);
  }

  private Descarga zip(
      UUID tenantId, Map<String, CoactivaOficina> catalogo, InformePedido pedido, YearMonth periodo) {
    Map<String, List<Fila>> porOficina = new LinkedHashMap<>();
    Optional<CoactivaInformeMensual> informe = informes.findByTenantIdAndPeriodo(tenantId, periodo.toString());
    if (informe.isPresent()) {
      fotos(tenantId, informe.get(), catalogo).forEach((nombre, filas) -> porOficina.put(nombre, buscar(filas, pedido.q())));
      if (porOficina.isEmpty()) {
        throw ApiException.badRequest("El informe de " + periodo + " todavía no tiene oficinas.");
      }
    } else {
      for (Fila f : construir(tenantId, filtroInforme(pedido), Set.of(), catalogo, periodo).filas()) {
        porOficina.computeIfAbsent(f.oficina() == null ? "SIN OFICINA" : f.oficina(), k -> new ArrayList<>()).add(f);
      }
    }
    java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
    try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(out)) {
      for (Map.Entry<String, List<Fila>> grupo : porOficina.entrySet()) {
        zip.putNextEntry(new java.util.zip.ZipEntry(nombreArchivo(grupo.getKey(), periodo)));
        zip.write(excelInforme(grupo.getValue(), pedido.columnas()));
        zip.closeEntry();
      }
    } catch (IOException ex) {
      throw new UncheckedIOException("No se pudo generar el zip del informe", ex);
    }
    return new Descarga("INFORME_MENSUAL_%s.zip".formatted(periodo), out.toByteArray());
  }

  private static byte[] excelInforme(List<Fila> filas, List<String> columnas) {
    if (columnas != null && !columnas.isEmpty()) {
      return CoactivaInformeColumnas.generar(filas, CoactivaInformeColumnas.elegir(columnas));
    }
    try (InputStream plantilla = new ClassPathResource(CoactivaMatrizExcel.PLANTILLA).getInputStream()) {
      return CoactivaMatrizExcel.generarOficial(plantilla, filas);
    } catch (IOException ex) {
      throw new UncheckedIOException("No se pudo generar el informe", ex);
    }
  }

  private YearMonth periodo(InformePedido pedido) {
    return periodo(pedido.periodo());
  }

  /** El mes pedido (por defecto el actual); no puede ser futuro. */
  YearMonth periodo(YearMonth pedido) {
    YearMonth actual = YearMonth.now(zona);
    YearMonth periodo = pedido == null ? actual : pedido;
    if (periodo.isAfter(actual)) {
      throw ApiException.badRequest("El mes del informe no puede ser posterior al actual.");
    }
    return periodo;
  }

  private static CoactivaBandejaService.Filtro filtroInforme(InformePedido pedido) {
    return new CoactivaBandejaService.Filtro(null, null, null, null, null, pedido == null ? null : pedido.q(), null);
  }

  // ---- Informe de etapas procesales (dos meses comparados) ----

  /** Fila del informe de etapas; {@code cambio} marca los juicios que cambiaron entre los dos meses. */
  public record EtapasFila(
      int nro,
      String operacion,
      String oficina,
      String uec,
      String coactivado,
      String juicio,
      BigDecimal cuantiaInicial,
      String etapaRegistrada,
      LocalDate fechaRegistrada,
      String observacionRegistrada,
      String etapaActualizada,
      LocalDate fechaActualizada,
      String observacionActualizada,
      String sae,
      boolean cambio) {}

  public record EtapasVista(
      String registrada,
      String actualizada,
      long total,
      long cambiaron,
      long sinEtapaConfirmada,
      List<ConteoOficina> porOficina,
      List<EtapasFila> filas,
      boolean recortada) {}

  /** Etapa de un juicio al cierre de un mes. */
  record Momento(String etapa, LocalDate fecha, String observacion) {}

  private record Etapas(List<EtapasFila> filas, long cambiaron, List<ConteoOficina> porOficina) {}

  @Transactional(readOnly = true)
  public Descarga descargarEtapas(
      CoactivaBandejaService.Filtro filtro,
      List<String> codigosOficina,
      YearMonth registrada,
      YearMonth actualizada,
      boolean soloCambios) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    YearMonth[] meses = meses(registrada, actualizada);
    Map<String, CoactivaOficina> catalogo = catalogo(tenantId);
    Set<String> elegidas = oficinasElegidas(codigosOficina, catalogo);
    Etapas etapas = construirEtapas(tenantId, filtro, elegidas, catalogo, meses[0], meses[1], soloCambios);
    List<CoactivaEtapasExcel.Fila> filas =
        etapas.filas().stream()
            .map(
                f ->
                    new CoactivaEtapasExcel.Fila(
                        f.nro(), f.operacion(), f.oficina(), f.uec(), f.coactivado(), f.juicio(), f.cuantiaInicial(),
                        f.etapaRegistrada(), f.fechaRegistrada(), f.observacionRegistrada(),
                        f.etapaActualizada(), f.fechaActualizada(), f.observacionActualizada(), f.sae()))
            .toList();
    String oficina = elegidas.size() == 1 ? catalogo.get(elegidas.iterator().next()).getNombre() : null;
    try (InputStream plantilla = new ClassPathResource(CoactivaEtapasExcel.PLANTILLA).getInputStream()) {
      byte[] bytes = CoactivaEtapasExcel.generar(plantilla, meses[0], meses[1], filas);
      return new Descarga(nombreArchivo("ETAPAS_PROCESALES", oficina, meses[1]), bytes);
    } catch (IOException ex) {
      throw new UncheckedIOException("No se pudo generar el informe de etapas", ex);
    }
  }

  @Transactional(readOnly = true)
  public EtapasVista vistaEtapas(
      CoactivaBandejaService.Filtro filtro,
      List<String> codigosOficina,
      YearMonth registrada,
      YearMonth actualizada,
      boolean soloCambios) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    UUID tenantId = AuthContext.require().tenantId();
    YearMonth[] meses = meses(registrada, actualizada);
    Map<String, CoactivaOficina> catalogo = catalogo(tenantId);
    Etapas etapas =
        construirEtapas(
            tenantId, filtro, oficinasElegidas(codigosOficina, catalogo), catalogo, meses[0], meses[1], soloCambios);
    return new EtapasVista(
        meses[0].toString(),
        meses[1].toString(),
        etapas.filas().size(),
        etapas.cambiaron(),
        etapas.filas().stream().filter(f -> f.etapaActualizada() == null).count(),
        etapas.porOficina(),
        etapas.filas().stream().limit(MAX_VISTA).toList(),
        etapas.filas().size() > MAX_VISTA);
  }

  /** Por defecto: mes anterior frente al mes actual. */
  private YearMonth[] meses(YearMonth registrada, YearMonth actualizada) {
    YearMonth hasta = actualizada != null ? actualizada : YearMonth.now(zona);
    YearMonth desde = registrada != null ? registrada : hasta.minusMonths(1);
    if (desde.isAfter(hasta)) {
      throw ApiException.badRequest("El mes registrado debe ser anterior o igual al mes actualizado.");
    }
    return new YearMonth[] {desde, hasta};
  }

  private Etapas construirEtapas(
      UUID tenantId,
      CoactivaBandejaService.Filtro filtro,
      Set<String> elegidas,
      Map<String, CoactivaOficina> catalogo,
      YearMonth registrada,
      YearMonth actualizada,
      boolean soloCambios) {
    Specification<CoactivaExpediente> spec = CoactivaBandejaService.specification(tenantId, filtro);
    if (!elegidas.isEmpty()) {
      spec = spec.and((root, query, cb) -> root.get("oficinaCodigo").in(elegidas));
    }
    List<CoactivaExpediente> lista =
        expedientes.findAll(spec, Sort.by(Sort.Direction.ASC, "oficinaCodigo", "nroJuicio"));
    List<UUID> ids = lista.stream().map(CoactivaExpediente::getId).toList();
    Map<UUID, List<CoactivaParticipante>> personas =
        ids.isEmpty()
            ? Map.of()
            : participantes.findByTenantIdAndExpedienteIdInAndDeletedAtIsNull(tenantId, ids).stream()
                .collect(Collectors.groupingBy(CoactivaParticipante::getExpedienteId));
    Map<UUID, List<CoactivaEtapaHistorial>> cambios =
        ids.isEmpty()
            ? Map.of()
            : historial.findByTenantIdAndExpedienteIdInOrderByCreatedAtAsc(tenantId, ids).stream()
                .collect(Collectors.groupingBy(CoactivaEtapaHistorial::getExpedienteId));
    Map<UUID, String> uecPorActa =
        actas
            .findAllById(
                lista.stream().map(CoactivaExpediente::getActaEntregaId).filter(Objects::nonNull).distinct().toList())
            .stream()
            .filter(a -> a.getUecNombre() != null)
            .collect(Collectors.toMap(CoactivaActa::getId, CoactivaActa::getUecNombre));
    String sae = tenants.findById(tenantId).map(Tenant::getName).orElse(null);
    LocalDate finRegistrada = registrada.atEndOfMonth();
    LocalDate finActualizada = actualizada.atEndOfMonth();

    List<EtapasFila> filas = new ArrayList<>();
    List<CoactivaExpediente> incluidos = new ArrayList<>();
    long cambiaron = 0;
    for (CoactivaExpediente e : lista) {
      List<CoactivaEtapaHistorial> hist = cambios.getOrDefault(e.getId(), List.of());
      Momento antes = etapaAl(e, hist, finRegistrada, zona);
      Momento ahora = etapaAl(e, hist, finActualizada, zona);
      boolean cambio = !Objects.equals(antes.etapa(), ahora.etapa());
      if (cambio) {
        cambiaron++;
      }
      if (soloCambios && !cambio) {
        continue;
      }
      CoactivaParticipante deudor =
          personas.getOrDefault(e.getId(), List.of()).stream()
              .filter(p -> CoactivaParticipante.DEUDOR.equals(p.getRol()))
              .findFirst()
              .orElse(null);
      incluidos.add(e);
      filas.add(
          new EtapasFila(
              filas.size() + 1,
              e.getNroOperacion(),
              nombreOficina(e.getOficinaCodigo(), catalogo),
              e.getActaEntregaId() == null ? null : uecPorActa.get(e.getActaEntregaId()),
              deudor == null ? null : deudor.getNombreCompleto(),
              e.getNroJuicio(),
              e.getMontoOriginal(),
              antes.etapa(),
              antes.fecha(),
              antes.observacion(),
              ahora.etapa(),
              ahora.fecha(),
              ahora.observacion() != null ? ahora.observacion() : e.getObservaciones(),
              sae,
              cambio));
    }
    return new Etapas(filas, cambiaron, conteoPorOficina(incluidos, catalogo));
  }

  /**
   * Etapa confirmada al cierre del día {@code fin}: el último cambio confirmado hasta esa fecha; si
   * el primer cambio es posterior, la etapa confirmada de la que partió; sin historial, la etapa
   * confirmada actual. Un expediente creado después de {@code fin} no tenía etapa.
   */
  static Momento etapaAl(CoactivaExpediente e, List<CoactivaEtapaHistorial> hist, LocalDate fin, ZoneId zona) {
    if (e.getCreatedAt() != null && e.getCreatedAt().atZone(zona).toLocalDate().isAfter(fin)) {
      return new Momento(null, null, null);
    }
    CoactivaEtapaHistorial ultimo = null;
    for (CoactivaEtapaHistorial h : hist) {
      if (!h.getCreatedAt().atZone(zona).toLocalDate().isAfter(fin)) {
        ultimo = h;
      }
    }
    LocalDate actuacion =
        e.getFechaUltimaActuacion() != null && !e.getFechaUltimaActuacion().isAfter(fin)
            ? e.getFechaUltimaActuacion()
            : null;
    if (ultimo != null) {
      LocalDate cambio = ultimo.getCreatedAt().atZone(zona).toLocalDate();
      LocalDate fecha = actuacion != null && actuacion.isAfter(cambio) ? actuacion : cambio;
      return new Momento(CoactivaMatrizEtapas.banco(ultimo.getEtapaNueva()), fecha, ultimo.getMotivo());
    }
    if (!hist.isEmpty()) {
      // Antes de la primera confirmación del periodo: la etapa confirmada de la que partió (o ninguna).
      return new Momento(CoactivaMatrizEtapas.banco(hist.get(0).getEtapaAnterior()), actuacion, null);
    }
    return new Momento(etapa(e), actuacion, null);
  }

  private static List<ConteoOficina> conteoPorOficina(
      List<CoactivaExpediente> lista, Map<String, CoactivaOficina> catalogo) {
    Map<String, Long> conteo =
        lista.stream()
            .collect(
                Collectors.groupingBy(
                    e -> e.getOficinaCodigo() == null ? "" : e.getOficinaCodigo(),
                    LinkedHashMap::new,
                    Collectors.counting()));
    return conteo.entrySet().stream()
        .map(
            c ->
                new ConteoOficina(
                    c.getKey().isEmpty() ? null : c.getKey(),
                    c.getKey().isEmpty() ? "Sin oficina" : nombreOficina(c.getKey(), catalogo),
                    c.getValue()))
        .toList();
  }

  private Map<String, CoactivaOficina> catalogo(UUID tenantId) {
    Map<String, CoactivaOficina> mapa = new LinkedHashMap<>();
    for (CoactivaOficina o : oficinas.findByTenantIdOrderBySortOrderAscNombreAsc(tenantId)) {
      mapa.put(o.getCodigo(), o);
    }
    return mapa;
  }

  /** Códigos pedidos, en mayúsculas y validados contra el catálogo. Vacío = todas las oficinas. */
  static Set<String> oficinasElegidas(List<String> codigos, Map<String, CoactivaOficina> catalogo) {
    Set<String> elegidas = new LinkedHashSet<>();
    if (codigos != null) {
      for (String codigo : codigos) {
        String limpio = codigo == null ? "" : codigo.trim().toUpperCase(java.util.Locale.ROOT);
        if (limpio.isEmpty()) {
          continue;
        }
        if (!catalogo.containsKey(limpio)) {
          throw ApiException.badRequest("La oficina " + limpio + " no existe.");
        }
        elegidas.add(limpio);
      }
    }
    return elegidas;
  }

  /**
   * Filas de BASE GENERAL. Con {@code periodo}, foto al cierre de ese mes: no entran los expedientes
   * creados después, la etapa es la confirmada a esa fecha, la anterior es la del cierre del mes
   * previo y la última actuación no pasa de ese día. Sin periodo, el estado actual.
   */
  private Matriz construir(
      UUID tenantId,
      CoactivaBandejaService.Filtro filtro,
      Set<String> elegidas,
      Map<String, CoactivaOficina> catalogo,
      YearMonth periodo) {
    LocalDate fin = periodo == null ? null : periodo.atEndOfMonth();
    LocalDate finAnterior = periodo == null ? null : periodo.minusMonths(1).atEndOfMonth();
    Specification<CoactivaExpediente> spec = CoactivaBandejaService.specification(tenantId, filtro);
    if (!elegidas.isEmpty()) {
      spec = spec.and((root, query, cb) -> root.get("oficinaCodigo").in(elegidas));
    }
    List<CoactivaExpediente> lista =
        expedientes.findAll(spec, Sort.by(Sort.Direction.ASC, "oficinaCodigo", "nroJuicio")).stream()
            .filter(e -> fin == null || e.getCreatedAt() == null || !e.getCreatedAt().atZone(zona).toLocalDate().isAfter(fin))
            .toList();
    List<UUID> ids = lista.stream().map(CoactivaExpediente::getId).toList();

    Map<UUID, List<CoactivaParticipante>> personas =
        ids.isEmpty()
            ? Map.of()
            : participantes.findByTenantIdAndExpedienteIdInAndDeletedAtIsNull(tenantId, ids).stream()
                .collect(Collectors.groupingBy(CoactivaParticipante::getExpedienteId));
    Map<UUID, List<CoactivaNotificacion>> notifs =
        ids.isEmpty()
            ? Map.of()
            : notificaciones
                .findByTenantIdAndExpedienteIdInAndDeletedAtIsNullOrderByFechaAscCreatedAtAsc(tenantId, ids)
                .stream()
                .collect(Collectors.groupingBy(CoactivaNotificacion::getExpedienteId));
    Map<UUID, List<CoactivaEtapaHistorial>> cambios =
        ids.isEmpty()
            ? Map.of()
            : historial.findByTenantIdAndExpedienteIdInOrderByCreatedAtAsc(tenantId, ids).stream()
                .collect(Collectors.groupingBy(CoactivaEtapaHistorial::getExpedienteId));
    Map<UUID, LocalDate> providenciaMedidas =
        ids.isEmpty()
            ? Map.of()
            : medidas.findByTenantIdAndExpedienteIdIn(tenantId, ids).stream()
                .filter(m -> m.getFecha() != null)
                .collect(
                    Collectors.toMap(
                        CoactivaMedida::getExpedienteId,
                        CoactivaMedida::getFecha,
                        (a, b) -> a.isBefore(b) ? a : b));
    Map<UUID, CoactivaDelegado> delegadosPorId =
        delegados.porIds(
            tenantId, lista.stream().map(CoactivaExpediente::getDelegadoId).filter(Objects::nonNull).distinct().toList());
    Map<UUID, String> uecPorActa =
        actas
            .findAllById(
                lista.stream().map(CoactivaExpediente::getActaEntregaId).filter(Objects::nonNull).distinct().toList())
            .stream()
            .filter(a -> a.getUecNombre() != null)
            .collect(Collectors.toMap(CoactivaActa::getId, CoactivaActa::getUecNombre));
    String bufete = tenants.findById(tenantId).map(Tenant::getName).orElse(null);
    Map<UUID, Map<String, Object>> datosIa = datosIaVigentes(tenantId, ids);
    Map<UUID, CoactivaOficioInforme.Columnas> oficiosPorExp = oficiosInforme.columnas(tenantId, ids, fin);
    Map<UUID, String> saePorId =
        usuarios
            .findAllById(
                lista.stream().map(CoactivaExpediente::getSaeUserId).filter(Objects::nonNull).distinct().toList())
            .stream()
            .collect(Collectors.toMap(AppUser::getId, AppUser::getDisplayName));

    List<Fila> filas = new ArrayList<>();
    List<Interviniente> intervinientes = new ArrayList<>();
    for (CoactivaExpediente e : lista) {
      List<CoactivaParticipante> gente = ordenar(personas.getOrDefault(e.getId(), List.of()));
      List<CoactivaNotificacion> notificacionesExp = notifs.getOrDefault(e.getId(), List.of());
      CoactivaDelegado delegado = e.getDelegadoId() == null ? null : delegadosPorId.get(e.getDelegadoId());
      CoactivaParticipante deudor =
          gente.stream().filter(p -> CoactivaParticipante.DEUDOR.equals(p.getRol())).findFirst().orElse(null);
      List<CoactivaEtapaHistorial> hist = cambios.getOrDefault(e.getId(), List.of());
      CoactivaEtapaHistorial ultimoCambio = fin == null ? ultimo(hist) : ultimoHasta(hist, fin);
      String etapa = fin == null ? etapa(e) : etapaAl(e, hist, fin, zona).etapa();
      String etapaAnterior =
          fin == null
              ? (ultimoCambio == null ? null : CoactivaMatrizEtapas.banco(ultimoCambio.getEtapaAnterior()))
              : etapaAl(e, hist, finAnterior, zona).etapa();
      LocalDate ultimaActuacion =
          fin == null || e.getFechaUltimaActuacion() == null || !e.getFechaUltimaActuacion().isAfter(fin)
              ? e.getFechaUltimaActuacion()
              : null;
      Map<String, Object> ia = datosIa.getOrDefault(e.getId(), Map.of());
      // Lo que no tiene columna en BD sale del análisis de IA y se marca; si existiera en BD, ganaría BD.
      Set<Integer> columnasIa = new LinkedHashSet<>();
      Object zonal = marcar(zonalIa(ia), CoactivaMatrizExcel.COL_ZONAL, columnasIa);
      Object autoPago = marcar(fechaIa(ia, "fecha_orden_pago_inmediato"), CoactivaMatrizExcel.COL_AUTO_PAGO, columnasIa);
      Object fechaConvenio = marcar(fechaIa(ia, "fecha_convenio"), CoactivaMatrizExcel.COL_FECHA_CONVENIO, columnasIa);
      Object resolucion =
          marcar(textoIa(ia, "numero_resolucion_facilidad"), CoactivaMatrizExcel.COL_RESOLUCION_CONVENIO, columnasIa);
      Object cuotas = marcar(cuotasIa(ia), CoactivaMatrizExcel.COL_CUOTAS_CONVENIO, columnasIa);
      CoactivaOficioInforme.Columnas oficiosExp = oficiosPorExp.get(e.getId());
      if (oficiosExp != null) {
        columnasIa.addAll(oficiosExp.sugeridas()); // vínculo sugerido, sin confirmar: amarillo
      }
      String sae = e.getSaeUserId() != null && saePorId.containsKey(e.getSaeUserId()) ? saePorId.get(e.getSaeUserId()) : bufete;

      filas.add(
          new Fila(
              e.getNroOperacion(),
              zonal,
              nombreOficina(e.getOficinaCodigo(), catalogo),
              e.getActaEntregaId() == null ? null : uecPorActa.get(e.getActaEntregaId()),
              deudor == null ? null : deudor.getNombreCompleto(),
              delegado == null ? null : delegado.getNombre(),
              sae,
              e.getNroJuicio(),
              etapa,
              ultimaActuacion,
              e.getFechaCitacionOpi(),
              providenciaMedidas.get(e.getId()),
              e.isConvenioUsado(),
              e.getObservaciones(),
              etapaAnterior,
              ultimoCambio == null ? null : ultimoCambio.getCreatedAt().atZone(zona).toLocalDate(),
              autoPago,
              fechaConvenio,
              resolucion,
              cuotas,
              columnasIa,
              oficiosExp == null ? Map.of() : oficiosExp.valores()));

      Set<UUID> sinNotificar = semaforo.participantesSinNotificarOpi(gente, notificacionesExp);
      Map<UUID, List<CoactivaNotificacion>> opiPorPersona =
          notificacionesExp.stream()
              .filter(n -> "OPI".equals(n.getActo()) && n.isValida() && n.getParticipanteId() != null)
              .collect(Collectors.groupingBy(CoactivaNotificacion::getParticipanteId));
      for (CoactivaParticipante p : gente) {
        List<CoactivaNotificacion> opi = opiPorPersona.getOrDefault(p.getId(), List.of());
        intervinientes.add(
            new Interviniente(
                e.getNroJuicio(),
                e.getNroOperacion(),
                rol(p),
                p.getNombreCompleto(),
                p.getIdentificacion(),
                p.getEmails() == null ? null : p.getEmails().replace(",", ", "),
                p.getTelefono(),
                unir(opi, n -> n.getFecha() == null ? null : DIA.format(n.getFecha()), " / "),
                unir(opi, CoactivaNotificacion::getMedio, ", "),
                !sinNotificar.contains(p.getId())));
      }
    }
    List<ConteoOficina> porOficina = conteoPorOficina(lista, catalogo);
    return new Matriz(filas, intervinientes, porOficina);
  }

  static String nombreOficina(String codigo, Map<String, CoactivaOficina> catalogo) {
    if (codigo == null) {
      return null;
    }
    CoactivaOficina o = catalogo.get(codigo);
    return o == null ? codigo : o.getNombre();
  }

  /** {@code datos_extraidos} del diagnóstico vigente de cada expediente, en una sola consulta. */
  private Map<UUID, Map<String, Object>> datosIaVigentes(UUID tenantId, List<UUID> ids) {
    if (ids.isEmpty()) {
      return Map.of();
    }
    Map<UUID, Map<String, Object>> datos = new HashMap<>();
    // vigentesDe filtra por tenant_id en el SQL, además de RLS.
    for (CoactivaAnalisis a : analisis.vigentesDe(tenantId, ids)) {
      CoactivaDiagnostico d = parser.parse(a.getResultado()).diagnostico();
      if (d != null && d.datosExtraidos() != null) {
        datos.put(a.getExpedienteId(), d.datosExtraidos());
      }
    }
    return datos;
  }

  private static Object marcar(Object valor, int columna, Set<Integer> columnasIa) {
    if (valor != null) {
      columnasIa.add(columna);
    }
    return valor;
  }

  /** Fecha de la IA como {@link LocalDate}; si no se puede interpretar, el texto literal. */
  static Object fechaIa(Map<String, Object> datos, String clave) {
    Object v = datos.get(clave);
    if (CoactivaFechaTexto.vacio(v)) {
      return null;
    }
    return CoactivaFechaTexto.interpretar(v).<Object>map(f -> f).orElse(v.toString().trim());
  }

  static Object textoIa(Map<String, Object> datos, String clave) {
    Object v = datos.get(clave);
    return CoactivaFechaTexto.vacio(v) ? null : v.toString().trim();
  }

  /** Número de cuotas como entero si es un número; si no, el texto literal. */
  static Object cuotasIa(Map<String, Object> datos) {
    Object v = datos.get("numero_cuotas");
    if (CoactivaFechaTexto.vacio(v)) {
      return null;
    }
    if (v instanceof Number n && n.doubleValue() == Math.rint(n.doubleValue())) {
      return n.intValue();
    }
    String s = v.toString().trim();
    return s.matches("\\d{1,4}") ? Integer.valueOf(s) : s;
  }

  /** «ZONAL 4» a partir de {@code numero_zona} («4», «Zona 4», «ZONAL 4»). */
  static String zonalIa(Map<String, Object> datos) {
    Object v = datos.get("numero_zona");
    if (CoactivaFechaTexto.vacio(v)) {
      return null;
    }
    String s = v.toString().trim();
    java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\d+").matcher(s);
    return m.find() ? "ZONAL " + Integer.parseInt(m.group()) : s.toUpperCase(java.util.Locale.ROOT);
  }

  /** Fila de la vista previa con el origen (BD o IA) de cada celda con valor. */
  static VistaFila vistaFila(Fila f) {
    Map<String, String> origen = new LinkedHashMap<>();
    origenDe(origen, "operacion", f.operacion(), false);
    origenDe(origen, "zonal", f.zonal(), f.columnasIa().contains(CoactivaMatrizExcel.COL_ZONAL));
    origenDe(origen, "oficina", f.oficina(), false);
    origenDe(origen, "uec", f.uec(), false);
    origenDe(origen, "cliente", f.cliente(), false);
    origenDe(origen, "delegado", f.delegado(), false);
    origenDe(origen, "sae", f.abogado(), false);
    origenDe(origen, "juicio", f.juicio(), false);
    origenDe(origen, "etapa", f.etapa(), false);
    origenDe(origen, "ultimaActuacion", f.ultimaActuacion(), false);
    origenDe(origen, "autoPago", f.autoPago(), f.columnasIa().contains(CoactivaMatrizExcel.COL_AUTO_PAGO));
    origenDe(origen, "fechaConvenio", f.fechaConvenio(), f.columnasIa().contains(CoactivaMatrizExcel.COL_FECHA_CONVENIO));
    origenDe(
        origen,
        "resolucionConvenio",
        f.resolucionConvenio(),
        f.columnasIa().contains(CoactivaMatrizExcel.COL_RESOLUCION_CONVENIO));
    origenDe(
        origen, "cuotasConvenio", f.cuotasConvenio(), f.columnasIa().contains(CoactivaMatrizExcel.COL_CUOTAS_CONVENIO));
    origenDe(origen, "etapaAnterior", f.etapaAnterior(), false);
    origenDe(origen, "fechaCambioEtapa", f.fechaCambioEtapa(), false);
    return new VistaFila(
        f.operacion(), f.zonal(), f.oficina(), f.uec(), f.cliente(), f.delegado(), f.abogado(), f.juicio(), f.etapa(),
        f.ultimaActuacion(), f.autoPago(), f.fechaConvenio(), f.resolucionConvenio(), f.cuotasConvenio(),
        f.etapaAnterior(), f.fechaCambioEtapa(), origen);
  }

  private static void origenDe(Map<String, String> origen, String campo, Object valor, boolean deIa) {
    if (valor != null) {
      origen.put(campo, deIa ? ORIGEN_IA : ORIGEN_BD);
    }
  }

  /**
   * Solo la etapa que confirmó la abogada: el informe lo entrega el estudio. Ni la reportada por el
   * banco en el acta ni la sugerida por la IA cuentan; sin confirmar queda vacía ("NO" en el Excel).
   */
  static String etapa(CoactivaExpediente e) {
    return CoactivaMatrizEtapas.banco(e.getEtapaVerificada());
  }

  /** {@code INFORME_MENSUAL_2026-05.xlsx}, o con la oficina si se pidió una sola. */
  static String nombreArchivo(String oficina, YearMonth mes) {
    return nombreArchivo("INFORME_MENSUAL", oficina, mes);
  }

  static String nombreArchivo(String prefijo, String oficina, YearMonth mes) {
    String limpio =
        oficina == null
            ? ""
            : oficina.toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9ÁÉÍÓÚÑ]+", "_").replaceAll("^_+|_+$", "");
    return limpio.isEmpty() ? "%s_%s.xlsx".formatted(prefijo, mes) : "%s_%s_%s.xlsx".formatted(prefijo, limpio, mes);
  }

  private static List<CoactivaParticipante> ordenar(List<CoactivaParticipante> lista) {
    List<CoactivaParticipante> copia = new ArrayList<>(lista);
    copia.sort(
        Comparator.comparing((CoactivaParticipante p) -> !CoactivaParticipante.DEUDOR.equals(p.getRol()))
            .thenComparing(CoactivaParticipante::getRol)
            .thenComparingInt(CoactivaParticipante::getOrden));
    return copia;
  }

  private static String rol(CoactivaParticipante p) {
    return CoactivaParticipante.DEUDOR.equals(p.getRol()) ? p.getRol() : p.getRol() + " " + p.getOrden();
  }

  /** Último cambio de etapa confirmado hasta el día {@code fin}. */
  private CoactivaEtapaHistorial ultimoHasta(List<CoactivaEtapaHistorial> lista, LocalDate fin) {
    CoactivaEtapaHistorial ultimo = null;
    for (CoactivaEtapaHistorial h : lista) {
      if (!h.getCreatedAt().atZone(zona).toLocalDate().isAfter(fin)) {
        ultimo = h;
      }
    }
    return ultimo;
  }

  private static CoactivaEtapaHistorial ultimo(List<CoactivaEtapaHistorial> lista) {
    return lista == null || lista.isEmpty() ? null : lista.get(lista.size() - 1);
  }

  private static String unir(
      List<CoactivaNotificacion> lista, Function<CoactivaNotificacion, String> campo, String separador) {
    String texto =
        lista.stream().map(campo).filter(Objects::nonNull).distinct().collect(Collectors.joining(separador));
    return texto.isEmpty() ? null : texto;
  }
}
