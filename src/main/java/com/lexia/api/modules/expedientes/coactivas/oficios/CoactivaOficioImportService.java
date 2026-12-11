package com.lexia.api.modules.expedientes.coactivas.oficios;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.CoactivaPermisos;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficina;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficinaRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipante;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipanteRepository;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioExcel.Oficio;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioSugerencias.Candidato;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioSugerencias.Pedido;
import com.lexia.api.modules.identity.AuthorizationService;
import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

/**
 * Importa la matriz de oficios de las abogadas (xlsx). Con {@code simular} devuelve el reporte sin
 * guardar. Reimportar actualiza lo importado antes (misma pestaña, número, sucursal y orden) salvo los
 * oficios que ya se editaron en Lexia; los vínculos solo se agregan, nunca se quitan.
 *
 * <p>El reporte no lleva nombres ni cédulas: pestaña, fila, número de oficio, juicio y motivo.
 */
@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaOficioImportService {

  private static final Logger LOG = LoggerFactory.getLogger(CoactivaOficioImportService.class);

  /** Tope de la matriz (regla 4.5): la real pesa unos 60 KB. */
  static final long MAX_BYTES = 10L * 1024 * 1024;

  /** Tipos que se piden por fecha de providencia y sucursal: se sugieren juicios. */
  static final Set<String> POR_FECHA = Set.of("SB", "SEPS", "MDT", "ANT", "ATM", "EMOV", "CTE");

  /** Sucursales de la matriz que no son una agencia sino dos; se asignan a la unidad (07/12). */
  private static final Map<String, String> ALIAS = Map.of("CHONE-EL CARMEN", "CHONE", "CHONE - EL CARMEN", "CHONE");

  public record Observacion(String pestana, Integer fila, String numero, String motivo) {}

  public record Reporte(
      boolean simulado,
      int oficios,
      int nuevos,
      int actualizados,
      int conservados,
      int lineasEmbargo,
      int reservados,
      int vinculados,
      int sugeridos,
      int sinVincular,
      int repetidos,
      int fechasMalas,
      List<String> sucursalesSinAgencia,
      List<String> juiciosNoEncontrados,
      List<String> pestanasIgnoradas,
      List<Observacion> revision,
      List<Observacion> descartadas) {}

  /** Lo que se decidió para un oficio de la matriz antes de guardar. */
  record Plan(Oficio oficio, String oficinaCodigo, List<Candidato> vinculos, List<Candidato> sugerencias, List<String> motivos) {}

  private final AuthorizationService authorization;
  private final CoactivaOficioRepository oficios;
  private final CoactivaOficioExpedienteRepository vinculos;
  private final CoactivaOficioEmbargoRepository lineas;
  private final CoactivaOficinaRepository oficinas;
  private final CoactivaExpedienteRepository expedientes;
  private final CoactivaParticipanteRepository participantes;
  private final CoactivaOficioSugerencias sugerencias;
  private final ZoneId zona;

  public CoactivaOficioImportService(
      AuthorizationService authorization,
      CoactivaOficioRepository oficios,
      CoactivaOficioExpedienteRepository vinculos,
      CoactivaOficioEmbargoRepository lineas,
      CoactivaOficinaRepository oficinas,
      CoactivaExpedienteRepository expedientes,
      CoactivaParticipanteRepository participantes,
      CoactivaOficioSugerencias sugerencias,
      @Value("${lexia.coactivas.plantillas.zona-horaria:America/Guayaquil}") String zonaHoraria) {
    this.authorization = authorization;
    this.oficios = oficios;
    this.vinculos = vinculos;
    this.lineas = lineas;
    this.oficinas = oficinas;
    this.expedientes = expedientes;
    this.participantes = participantes;
    this.sugerencias = sugerencias;
    this.zona = ZoneId.of(zonaHoraria);
  }

  @Transactional
  public Reporte importar(MultipartFile file, boolean simular) {
    authorization.requirePermission(CoactivaPermisos.CONFIGURAR);
    AuthPrincipal principal = AuthContext.require();
    byte[] bytes = leerArchivo(file);
    CoactivaOficioExcel.Lectura lectura;
    try {
      lectura = CoactivaOficioExcel.leer(bytes, LocalDate.now(zona));
    } catch (IOException | RuntimeException ex) {
      LOG.warn("Matriz de oficios ilegible bytes={} error={}", bytes.length, ex.getClass().getSimpleName());
      throw ApiException.badRequest("No se pudo leer el Excel de oficios.");
    }
    Reporte reporte = importar(principal.tenantId(), principal.userId(), lectura, simular);
    LOG.info(
        "Importación de oficios tenant={} simulado={} oficios={} nuevos={} actualizados={} vinculados={} sugeridos={} revision={}",
        principal.tenantId(), simular, reporte.oficios(), reporte.nuevos(), reporte.actualizados(),
        reporte.vinculados(), reporte.sugeridos(), reporte.revision().size());
    return reporte;
  }

  static byte[] leerArchivo(MultipartFile file) {
    if (file == null || file.isEmpty()) {
      throw ApiException.badRequest("Adjunta la matriz de oficios (.xlsx).");
    }
    if (file.getSize() > MAX_BYTES) {
      throw ApiException.badRequest("La matriz de oficios supera los 10 MB.");
    }
    String nombre = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase(Locale.ROOT);
    if (!nombre.endsWith(".xlsx")) {
      throw ApiException.badRequest("La matriz de oficios debe ser un archivo .xlsx.");
    }
    byte[] bytes;
    try {
      bytes = file.getBytes();
    } catch (IOException ex) {
      throw ApiException.badRequest("No se pudo leer el archivo.");
    }
    // Firma ZIP (regla 4.2): un .xlsx es un ZIP.
    if (bytes.length < 4 || bytes[0] != 'P' || bytes[1] != 'K' || bytes[2] != 3 || bytes[3] != 4) {
      throw ApiException.badRequest("El archivo no es un Excel .xlsx válido.");
    }
    return bytes;
  }

  Reporte importar(UUID tenantId, UUID usuario, CoactivaOficioExcel.Lectura lectura, boolean simular) {
    Map<String, String> catalogo = catalogo(tenantId);
    List<Oficio> filas = lectura.oficios();

    // Juicios por número.
    Set<String> juicios = new LinkedHashSet<>();
    filas.forEach(o -> juicios.addAll(o.juicios()));
    Map<String, UUID> porJuicio =
        juicios.isEmpty()
            ? Map.of()
            : expedientes.findByTenantIdAndNroJuicioInAndDeletedAtIsNull(tenantId, juicios).stream()
                .collect(Collectors.toMap(CoactivaExpediente::getNroJuicio, CoactivaExpediente::getId, (a, b) -> a));

    // Cédula, solo si la fila no trae juicio (LEV a veces).
    Set<String> cedulas = new LinkedHashSet<>();
    filas.stream().filter(o -> o.juicios().isEmpty() && o.cedula() != null).forEach(o -> cedulas.add(o.cedula()));
    Map<String, Set<UUID>> porCedula = new HashMap<>();
    if (!cedulas.isEmpty()) {
      for (CoactivaParticipante p : participantes.findByTenantIdAndIdentificacionInAndDeletedAtIsNull(tenantId, cedulas)) {
        porCedula.computeIfAbsent(p.getIdentificacion(), k -> new LinkedHashSet<>()).add(p.getExpedienteId());
      }
    }

    // Oficina de cada fila y pedidos de sugerencia por fecha.
    Map<Oficio, String> oficinaDe = new java.util.IdentityHashMap<>();
    Set<String> sinAgencia = new TreeSet<>();
    List<Pedido> pedidos = new ArrayList<>();
    for (Oficio o : filas) {
      String codigo = oficina(o.sucursal(), catalogo);
      if (o.sucursal() != null && codigo == null) {
        sinAgencia.add(o.sucursal());
      }
      oficinaDe.put(o, codigo);
      if (POR_FECHA.contains(o.numero().tipo()) && o.juicios().isEmpty() && o.fechaProvidencia() != null && codigo != null) {
        pedidos.add(new Pedido(codigo, o.fechaProvidencia()));
      }
    }
    Map<Pedido, List<Candidato>> candidatos = sugerencias.buscar(tenantId, pedidos);

    Set<String> noEncontrados = new TreeSet<>();
    List<Plan> planes = new ArrayList<>();
    for (Oficio o : filas) {
      List<String> motivos = new ArrayList<>(o.motivos());
      String codigo = oficinaDe.get(o);
      if (o.sucursal() != null && codigo == null) {
        motivos.add("Sucursal sin agencia en el catálogo: %s".formatted(o.sucursal()));
      }
      List<Candidato> vinc = new ArrayList<>();
      List<Candidato> sug = new ArrayList<>();
      for (String j : o.juicios()) {
        UUID id = porJuicio.get(j);
        if (id == null) {
          noEncontrados.add(j);
          motivos.add("Juicio %s no está en Lexia".formatted(j));
        } else {
          vinc.add(new Candidato(id, CoactivaOficioExpediente.POR_JUICIO));
        }
      }
      if (o.juicios().isEmpty() && o.cedula() != null) {
        porCedula.getOrDefault(o.cedula(), Set.of()).forEach(id -> sug.add(new Candidato(id, CoactivaOficioExpediente.POR_CEDULA)));
      }
      if (codigo != null && o.fechaProvidencia() != null) {
        sug.addAll(candidatos.getOrDefault(new Pedido(codigo, o.fechaProvidencia()), List.of()));
      }
      planes.add(new Plan(o, codigo, vinc, sug, motivos));
    }

    Contadores c = simular ? new Contadores() : guardar(tenantId, usuario, planes);
    List<Observacion> revision = new ArrayList<>();
    int repetidos = 0;
    int fechasMalas = 0;
    for (Plan p : planes) {
      for (String m : p.motivos()) {
        revision.add(new Observacion(p.oficio().pestana(), p.oficio().filas().get(0), p.oficio().numero().texto(), m));
        if (m.startsWith("Número repetido")) repetidos++;
        if (m.startsWith("Fecha de")) fechasMalas++;
      }
    }
    List<Observacion> descartadas =
        lectura.descartadas().stream().map(d -> new Observacion(d.pestana(), d.filaExcel(), null, d.motivo())).toList();
    return new Reporte(
        simular,
        planes.size(),
        c.nuevos,
        c.actualizados,
        c.conservados,
        planes.stream().mapToInt(p -> p.oficio().lineas().size()).sum(),
        (int) planes.stream().filter(p -> p.oficio().soloNumero()).count(),
        planes.stream().mapToInt(p -> p.vinculos().size()).sum(),
        planes.stream().mapToInt(p -> p.sugerencias().size()).sum(),
        (int) planes.stream().filter(p -> !p.oficio().soloNumero() && p.vinculos().isEmpty() && p.sugerencias().isEmpty()).count(),
        repetidos,
        fechasMalas,
        List.copyOf(sinAgencia),
        List.copyOf(noEncontrados),
        lectura.pestanasIgnoradas(),
        revision,
        descartadas);
  }

  private static final class Contadores {
    int nuevos;
    int actualizados;
    int conservados;
  }

  private Contadores guardar(UUID tenantId, UUID usuario, List<Plan> planes) {
    Contadores c = new Contadores();
    Map<String, CoactivaOficio> existentes =
        planes.isEmpty()
            ? Map.of()
            : oficios
                .findByTenantIdAndOrigenAndClaveImportacionIn(
                    tenantId, CoactivaOficio.IMPORTADO, planes.stream().map(p -> p.oficio().clave()).toList())
                .stream()
                .collect(Collectors.toMap(CoactivaOficio::getClaveImportacion, Function.identity()));
    Map<UUID, Set<UUID>> yaVinculados = new HashMap<>();
    if (!existentes.isEmpty()) {
      for (CoactivaOficioExpediente v :
          vinculos.findByTenantIdAndOficioIdIn(tenantId, existentes.values().stream().map(CoactivaOficio::getId).toList())) {
        yaVinculados.computeIfAbsent(v.getOficioId(), k -> new LinkedHashSet<>()).add(v.getExpedienteId());
      }
    }
    List<CoactivaOficioExpediente> nuevosVinculos = new ArrayList<>();
    for (Plan p : planes) {
      Oficio o = p.oficio();
      CoactivaOficio oficio = existentes.get(o.clave());
      if (oficio == null) {
        oficio = CoactivaOficio.create(tenantId, o.numero(), o.numeroLiteral(), CoactivaOficio.IMPORTADO, usuario);
        oficio.datosImportados(o, p.oficinaCodigo(), o.clave());
        oficio.marcarRevision(p.motivos());
        oficios.save(oficio);
        guardarLineas(tenantId, oficio, o);
        c.nuevos++;
      } else if (oficio.isEditadoEnLexia()) {
        c.conservados++;
      } else {
        oficio.datosImportados(o, p.oficinaCodigo(), o.clave());
        oficio.limpiarRevision();
        oficio.marcarRevision(p.motivos());
        oficios.save(oficio);
        lineas.deleteByTenantIdAndOficioId(tenantId, oficio.getId());
        guardarLineas(tenantId, oficio, o);
        c.actualizados++;
      }
      Set<UUID> ya = yaVinculados.getOrDefault(oficio.getId(), new LinkedHashSet<>());
      for (Candidato v : p.vinculos()) {
        if (ya.add(v.expedienteId())) {
          nuevosVinculos.add(CoactivaOficioExpediente.vinculado(tenantId, oficio.getId(), v.expedienteId(), v.motivo(), usuario));
        }
      }
      for (Candidato v : p.sugerencias()) {
        if (ya.add(v.expedienteId())) {
          nuevosVinculos.add(CoactivaOficioExpediente.sugerido(tenantId, oficio.getId(), v.expedienteId(), v.motivo()));
        }
      }
    }
    vinculos.saveAll(nuevosVinculos);
    return c;
  }

  private void guardarLineas(UUID tenantId, CoactivaOficio oficio, Oficio o) {
    List<CoactivaOficioEmbargo> nuevas = new ArrayList<>();
    for (int i = 0; i < o.lineas().size(); i++) {
      nuevas.add(CoactivaOficioEmbargo.de(tenantId, oficio.getId(), i + 1, o.lineas().get(i)));
    }
    lineas.saveAll(nuevas);
  }

  /** Nombre y código normalizados de cada agencia -> código. */
  private Map<String, String> catalogo(UUID tenantId) {
    Map<String, String> mapa = new HashMap<>();
    for (CoactivaOficina o : oficinas.findByTenantIdOrderBySortOrderAscNombreAsc(tenantId)) {
      mapa.put(CoactivaOficioExcel.normal(o.getCodigo().replace('_', ' ')), o.getCodigo());
      mapa.put(CoactivaOficioExcel.normal(o.getNombre()), o.getCodigo());
    }
    return mapa;
  }

  /**
   * Agencia de la sucursal escrita en la matriz: por nombre o código, sin número final
   * («GUAYAQUIL 2» -> GUAYAQUIL), y los alias de agencias compartidas («CHONE-EL CARMEN» -> CHONE).
   */
  static String oficina(String sucursal, Map<String, String> catalogo) {
    if (sucursal == null) {
      return null;
    }
    String n = CoactivaOficioExcel.normal(sucursal);
    String alias = ALIAS.get(n);
    if (alias != null && catalogo.containsValue(alias)) {
      return alias;
    }
    String codigo = catalogo.get(n);
    if (codigo == null) {
      codigo = catalogo.get(n.replaceAll("\\s*\\d+$", ""));
    }
    return codigo;
  }
}
