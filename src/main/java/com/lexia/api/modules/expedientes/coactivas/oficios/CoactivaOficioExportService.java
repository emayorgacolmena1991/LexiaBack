package com.lexia.api.modules.expedientes.coactivas.oficios;

import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.LineaItem;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.OficioItem;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.DataFormat;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Excel de la matriz NUMERO DE OFICIOS. Parte de la plantilla de las abogadas
 * ({@code templates/coactivas/PLANTILLA_NUMERO_DE_OFICIOS.xlsx}): conserva títulos, encabezados, estilos y anchos,
 * y solo escribe filas bajo el encabezado. Cada columna se asocia por el texto de su encabezado.
 */
@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaOficioExportService {

  static final String PLANTILLA = "templates/coactivas/PLANTILLA_NUMERO_DE_OFICIOS.xlsx";
  private static final String FORMATO_FECHA = "dd/mm/yyyy";

  /**
   * Hoja de la matriz. {@code hoja}: nombre sin año (la plantilla trae «SB 2026», por ejemplo). {@code id}: pestaña
   * de la pantalla que la descarga sola. {@code etiqueta}: parte del nombre del archivo individual.
   */
  record Pestana(String hoja, String id, String etiqueta, Set<String> tipos) {}

  static final List<Pestana> PESTANAS = List.of(
      new Pestana("SB", "SB", "SB", Set.of("SB")),
      new Pestana("SEPS", "SEPS", "SEPS", Set.of("SEPS")),
      new Pestana("LEVANTAMIENTO SEPS Y SB", "LEV", "LEVANTAMIENTO", Set.of("LEV")),
      new Pestana("EMBARGOS", "EMB", "EMBARGOS", Set.of("EMB")),
      new Pestana("MDT", "MDT", "MDT", Set.of("MDT")),
      new Pestana("ANT, EMOV, ATM, CTE", "TRANSITO", "ANT-EMOV-ATM-CTE", Set.of("ANT", "EMOV", "ATM", "CTE")),
      new Pestana("EMB. BIENES INMUEBLE", "EBI", "EMB-BIENES-INMUEBLE", Set.of("EBI")));

  /** Archivo listo para descargar: nombre y contenido. */
  public record Exportacion(String nombre, byte[] contenido) {}

  /** Qué dato va en cada columna, según el texto del encabezado. */
  enum Campo {
    ITEM, NUMERO, PROCESO_O_FECHA, PROCESO, FECHA_PROVIDENCIA, OBJETIVO, COACTIVADO, CEDULA, SUCURSAL, PROVINCIA,
    ENTIDAD_DESTINO, TRAMITE, FECHA_OFICIO, FECHA_ENVIO, RESPUESTA_NUMERO, RESPUESTA_FECHA,
    OFICIO_BANCO, MONTO, ENTIDAD_FINANCIERA, CUENTA, TRAMITE_LINEA, FECHA_ENVIO_LINEA, TRANSFERIDO, GESTION;

    /** Campo de un encabezado de la plantilla; nulo si no se reconoce (la columna queda vacía). */
    static Campo de(String encabezado) {
      String t = normal(encabezado);
      if (t.equals("ITEM")) return ITEM;
      if (t.equals("NRO. OFICIO")) return NUMERO;
      if (t.equals("NUMERO DE OFICIO")) return OFICIO_BANCO;
      if (t.startsWith("NUMERO DE PROCESO/FECHA") || t.startsWith("FECHA PROVIDENCIA/")) return PROCESO_O_FECHA;
      if (t.equals("NUMERO DE PROCESO") || t.equals("NUMERO DE PROCESO/")) return PROCESO;
      if (t.equals("FECHA PROVIDENCIA")) return FECHA_PROVIDENCIA;
      if (t.equals("OBJETIVO DE LA MEDIDA CAUTELAR")) return OBJETIVO;
      if (t.equals("COACTIVADO")) return COACTIVADO;
      if (t.equals("CEDULA")) return CEDULA;
      if (t.equals("SUCURSAL") || t.equals("UEC")) return SUCURSAL;
      if (t.equals("PROVINCIA")) return PROVINCIA;
      if (t.equals("INSTITUCION FINANCIERA") || t.equals("ENTIDAD A LA QUE SE DIRIGE")) return ENTIDAD_DESTINO;
      if (t.equals("NUMERO DE TRAMITE")) return TRAMITE;
      if (t.equals("N. DE TRAMITE")) return TRAMITE_LINEA;
      if (t.equals("FECHA DE OFICIO")) return FECHA_OFICIO;
      if (t.equals("FECHA DE ENVIO A SB") || t.equals("FECHA DE ENVIO A SEPS")) return FECHA_ENVIO;
      if (t.equals("FECHA DE ENVIO")) return FECHA_ENVIO_LINEA;
      if (t.contains("ENVIO DE OFICIO")) return FECHA_ENVIO;
      if (t.startsWith("NRO. OFICIO RECIBIDO")) return RESPUESTA_NUMERO;
      if (t.startsWith("FECHA RESPUESTA A OFICIO") || t.equals("FECHA DE RECIBIDO")) return RESPUESTA_FECHA;
      if (t.equals("MONTO DEL EMBARGO")) return MONTO;
      if (t.equals("ENTIDAD FINANCIERA")) return ENTIDAD_FINANCIERA;
      if (t.equals("NUMERO DE CUENTA")) return CUENTA;
      if (t.equals("FUERON TRANSFERIDOS LOS VALORES")) return TRANSFERIDO;
      if (t.equals("GESTIONES")) return GESTION;
      return null;
    }
  }

  private final CoactivaOficioService oficios;

  public CoactivaOficioExportService(CoactivaOficioService oficios) {
    this.oficios = oficios;
  }

  /**
   * Excel del año y oficina. Sin {@code pestanaId}: las siete hojas ({@code NUMERO_DE_OFICIOS_<AÑO>.xlsx}).
   * Con él: solo esa hoja ({@code OFICIOS_<TIPO>_<AÑO>.xlsx}).
   */
  @Transactional(readOnly = true)
  public Exportacion exportar(int anio, String oficina, String pestanaId) {
    Pestana elegida = pestanaId == null || pestanaId.isBlank() ? null : buscarPestana(pestanaId);
    List<OficioItem> lista =
        oficios.listar(anio, null, oficina, false).stream()
            .sorted(Comparator.comparing(OficioItem::secuencial, Comparator.nullsLast(Comparator.naturalOrder())))
            .toList();
    Map<UUID, String> cedulas = oficios.cedulasPrincipales(lista);
    String nombre = elegida == null
        ? "NUMERO_DE_OFICIOS_" + anio + ".xlsx"
        : "OFICIOS_" + elegida.etiqueta() + "_" + anio + ".xlsx";
    try (XSSFWorkbook libro = abrirPlantilla(); ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
      // De atrás hacia delante para poder borrar hojas sin mover los índices pendientes.
      for (int i = libro.getNumberOfSheets() - 1; i >= 0; i--) {
        Sheet hoja = libro.getSheetAt(i);
        Pestana p = pestanaDe(hoja.getSheetName());
        if (p == null) {
          continue;
        }
        if (elegida != null && p != elegida) {
          libro.removeSheetAt(i);
          continue;
        }
        libro.setSheetName(i, hoja.getSheetName().replaceAll("\\d{4}$", String.valueOf(anio)));
        llenar(libro, hoja, p, lista, cedulas);
      }
      libro.write(salida);
      return new Exportacion(nombre, salida.toByteArray());
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
  }

  private static XSSFWorkbook abrirPlantilla() throws IOException {
    try (InputStream in = new ClassPathResource(PLANTILLA).getInputStream()) {
      return new XSSFWorkbook(in);
    }
  }

  private static Pestana buscarPestana(String id) {
    String buscado = id.trim().toUpperCase(Locale.ROOT);
    for (Pestana p : PESTANAS) {
      if (p.id().equals(buscado) || p.tipos().contains(buscado)) {
        return p;
      }
    }
    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Tipo de oficio no válido para el Excel: " + id);
  }

  /** La hoja de la plantilla con ese nombre, sin el año ni espacios sobrantes. */
  private static Pestana pestanaDe(String nombreHoja) {
    String base = nombreHoja.trim().replaceAll("\\s+\\d{4}$", "");
    for (Pestana p : PESTANAS) {
      if (p.hoja().equals(base)) {
        return p;
      }
    }
    return null;
  }

  private static void llenar(XSSFWorkbook libro, Sheet hoja, Pestana p, List<OficioItem> lista, Map<UUID, String> cedulas) {
    int cabecera = filaCabecera(hoja);
    Row encabezados = hoja.getRow(cabecera);
    int columnas = encabezados.getLastCellNum();
    List<Campo> campos = new ArrayList<>();
    for (int c = 0; c < columnas; c++) {
      Cell celda = encabezados.getCell(c, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
      campos.add(celda == null ? null : Campo.de(celda.getStringCellValue()));
    }
    // Estilo de cada columna: el de la primera fila de datos de la plantilla (Arial, bordes finos).
    Row modelo = hoja.getRow(cabecera + 1);
    CellStyle[] estilos = new CellStyle[columnas];
    for (int c = 0; c < columnas; c++) {
      Cell celda = modelo == null ? null : modelo.getCell(c, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
      estilos[c] = celda == null ? null : celda.getCellStyle();
    }
    Map<Integer, CellStyle> estilosFecha = new HashMap<>();
    DataFormat formato = libro.createDataFormat();
    int fila = cabecera + 1;
    int item = 0;
    for (OficioItem o : lista) {
      if (!p.tipos().contains(o.tipo())) {
        continue;
      }
      // Un oficio con líneas (embargo) ocupa una fila por línea; sin líneas, una sola fila sin datos de línea.
      List<LineaItem> filas = o.lineas() == null || o.lineas().isEmpty() ? Collections.singletonList(null) : o.lineas();
      for (LineaItem l : filas) {
        Row r = hoja.getRow(fila) != null ? hoja.getRow(fila) : hoja.createRow(fila);
        fila++;
        item++;
        for (int c = 0; c < columnas; c++) {
          Cell celda = r.getCell(c, Row.MissingCellPolicy.CREATE_NULL_AS_BLANK);
          if (estilos[c] != null) {
            celda.setCellStyle(estilos[c]);
          }
          Campo campo = campos.get(c);
          Object valor = campo == Campo.ITEM ? (Object) item : campo == null ? null : valor(campo, o, l, cedulas);
          escribir(libro, celda, valor, estilos[c], estilosFecha, formato, c);
        }
      }
    }
  }

  /** La fila de encabezados es la que tiene ITEM en la primera columna: fila 2 en unas hojas, fila 1 en otras. */
  private static int filaCabecera(Sheet hoja) {
    for (int i = 0; i <= 1; i++) {
      Row r = hoja.getRow(i);
      Cell primera = r == null ? null : r.getCell(0, Row.MissingCellPolicy.RETURN_BLANK_AS_NULL);
      if (primera != null && "ITEM".equals(normal(primera.getStringCellValue()))) {
        return i;
      }
    }
    throw new IllegalStateException("La hoja " + hoja.getSheetName() + " no tiene fila de encabezados ITEM");
  }

  private static Object valor(Campo campo, OficioItem o, LineaItem l, Map<UUID, String> cedulas) {
    return switch (campo) {
      case ITEM -> null;
      case NUMERO -> o.numero();
      case PROCESO_O_FECHA -> o.proceso() != null && !o.proceso().isBlank() ? o.proceso() : o.fechaProvidencia();
      case PROCESO -> o.proceso();
      case FECHA_PROVIDENCIA -> o.fechaProvidencia();
      case OBJETIVO -> o.objetivo();
      case COACTIVADO -> o.coactivado();
      case CEDULA -> cedulas.get(o.id());
      case SUCURSAL -> o.sucursal();
      case PROVINCIA -> o.provincia();
      case ENTIDAD_DESTINO -> o.entidadDestino();
      case TRAMITE -> o.nroTramite();
      case FECHA_OFICIO -> o.fechaOficio();
      case FECHA_ENVIO -> o.fechaEnvio();
      case RESPUESTA_NUMERO -> o.respuestaNumero();
      case RESPUESTA_FECHA -> o.respuestaFecha();
      case OFICIO_BANCO -> l == null ? null : l.oficioBanco();
      case MONTO -> l == null ? null : l.monto();
      case ENTIDAD_FINANCIERA -> l == null ? null : l.entidadFinanciera();
      case CUENTA -> l == null ? null : l.cuentas();
      case TRAMITE_LINEA -> l == null ? null : l.nroTramite();
      case FECHA_ENVIO_LINEA -> l == null ? null : l.fechaEnvio();
      case TRANSFERIDO -> l == null ? null : siNo(l.transferido());
      case GESTION -> l == null ? null : l.gestion();
    };
  }

  private static String siNo(Boolean valor) {
    return valor == null ? null : (valor ? "SI" : "NO");
  }

  private static void escribir(
      XSSFWorkbook libro, Cell celda, Object valor, CellStyle base, Map<Integer, CellStyle> fechas, DataFormat formato, int col) {
    if (valor == null) {
      return;
    }
    if (valor instanceof LocalDate d) {
      CellStyle estilo = fechas.computeIfAbsent(col, k -> {
        CellStyle s = libro.createCellStyle();
        if (base != null) {
          s.cloneStyleFrom(base);
        }
        s.setDataFormat(formato.getFormat(FORMATO_FECHA));
        return s;
      });
      celda.setCellValue(d.atStartOfDay());
      celda.setCellStyle(estilo);
    } else if (valor instanceof Number n) {
      celda.setCellValue(n.doubleValue());
    } else if (valor instanceof LocalDateTime d) {
      celda.setCellValue(d);
    } else {
      celda.setCellValue(valor.toString());
    }
  }

  /** Clave de comparación de encabezados: sin tildes, mayúsculas ni espacios repetidos. */
  static String normal(String s) {
    String sinTildes = Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    return sinTildes.replace(' ', ' ').replaceAll("\\s+", " ").trim().toUpperCase(Locale.ROOT);
  }
}
