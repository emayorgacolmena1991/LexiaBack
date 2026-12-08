package com.lexia.api.modules.expedientes.coactivas.oficios;

import com.lexia.api.modules.expedientes.coactivas.CoactivaFechaTexto;
import com.lexia.api.modules.expedientes.coactivas.CoactivaTexto;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DateUtil;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Lee la matriz de oficios de las abogadas (una pestaña por tipo) y la agrupa en oficios. No toca la
 * BD: el servicio decide oficina, vínculos y qué se guarda.
 *
 * <p>Las columnas se reconocen por el nombre de la cabecera, no por la posición. Una fila con el mismo
 * número, pestaña, sucursal y trámite que otra es el mismo oficio (en EMBARGOS, una línea más: otra
 * cuenta u otro banco). El mismo número en grupos distintos es un repetido y va a revisión.
 */
final class CoactivaOficioExcel {

  /** Tope de filas por pestaña: la matriz real tiene menos de 400. */
  static final int MAX_FILAS = 5_000;

  enum Campo {
    NUMERO, PROCESO, FECHA_PROVIDENCIA, OBJETIVO, SUCURSAL, PROVINCIA, TRAMITE, FECHA_OFICIO, FECHA_ENVIO,
    RESPUESTA_NUMERO, RESPUESTA_FECHA, COACTIVADO, CEDULA, ENTIDAD_DESTINO, MONTO, ENTIDAD_FINANCIERA,
    OFICIO_BANCO, CUENTAS, TRANSFERIDO, GESTION
  }

  record LineaEmbargo(
      BigDecimal monto,
      String entidadFinanciera,
      String oficioBanco,
      String cuentas,
      String tramite,
      LocalDate fechaOficio,
      LocalDate fechaEnvio,
      Boolean transferido,
      String gestion) {}

  /** Una fila leída. {@code numero} null = el número no tiene el formato esperado. */
  record Fila(
      String pestana,
      int filaExcel,
      String numeroLiteral,
      CoactivaOficioNumero numero,
      String proceso,
      List<String> juicios,
      LocalDate fechaProvidencia,
      String parte,
      String objetivo,
      String sucursal,
      String provincia,
      String tramite,
      LocalDate fechaOficio,
      LocalDate fechaEnvio,
      String respuestaNumero,
      LocalDate respuestaFecha,
      String coactivado,
      String cedula,
      String entidadDestino,
      LineaEmbargo linea,
      List<String> motivos,
      boolean soloNumero) {}

  /** Un oficio: la primera fila del grupo, sus líneas de embargo y los motivos de revisión. */
  record Oficio(
      String pestana,
      String tipoPestana,
      String clave,
      List<Integer> filas,
      String numeroLiteral,
      CoactivaOficioNumero numero,
      String proceso,
      Set<String> juicios,
      LocalDate fechaProvidencia,
      String parte,
      String objetivo,
      String sucursal,
      String provincia,
      String tramite,
      LocalDate fechaOficio,
      LocalDate fechaEnvio,
      String respuestaNumero,
      LocalDate respuestaFecha,
      String coactivado,
      String cedula,
      String entidadDestino,
      List<LineaEmbargo> lineas,
      List<String> motivos,
      boolean soloNumero) {}

  /** Fila que no se pudo importar (número ilegible) o pestaña desconocida. */
  record Descartada(String pestana, int filaExcel, String motivo) {}

  record Lectura(List<Oficio> oficios, List<Descartada> descartadas, List<String> pestanasIgnoradas) {}

  private static final Pattern JUICIO = Pattern.compile("(?<!\\d)\\d{2,4}\\s*-\\s*\\d{4}\\s*-\\s*\\d{2,6}(?!\\d)");
  private static final Pattern PARTE = Pattern.compile("(?i)\\bPARTE\\s*(\\d+)\\b");

  private CoactivaOficioExcel() {}

  static Lectura leer(byte[] xlsx, LocalDate hoy) throws IOException {
    List<Fila> filas = new ArrayList<>();
    List<Descartada> descartadas = new ArrayList<>();
    List<String> ignoradas = new ArrayList<>();
    Map<String, String> tipoPorPestana = new LinkedHashMap<>();
    try (Workbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
      for (Sheet hoja : wb) {
        String pestana = hoja.getSheetName().trim();
        String tipo = tipoDePestana(pestana);
        if (tipo == null) {
          ignoradas.add(pestana);
          continue;
        }
        tipoPorPestana.put(pestana, tipo);
        leerHoja(hoja, pestana, tipo, hoy, filas, descartadas);
      }
    }
    return new Lectura(agrupar(filas, tipoPorPestana), descartadas, ignoradas);
  }

  /** LEV, EBI, EMB, SEPS, SB, MDT o TRANSITO (ANT/ATM/EMOV/CTE); null si no es una pestaña de oficios. */
  static String tipoDePestana(String nombre) {
    String n = normal(nombre);
    if (n.contains("LEVANTAMIENTO")) return "LEV";
    if (n.contains("BIENES")) return "EBI";
    if (n.contains("EMBARGO")) return "EMB";
    if (n.contains("SEPS")) return "SEPS";
    if (n.matches("(^|.*\\W)SB(\\W.*|$)")) return "SB";
    if (n.contains("MDT")) return "MDT";
    if (n.matches("(^|.*\\W)(ANT|ATM|EMOV|CTE)(\\W.*|$)")) return "TRANSITO";
    return null;
  }

  /** ¿El tipo del número corresponde a la pestaña? */
  static boolean tipoEsperado(String tipoPestana, String tipoNumero) {
    return "TRANSITO".equals(tipoPestana)
        ? CoactivaOficio.TRANSITO.contains(tipoNumero)
        : tipoPestana.equals(tipoNumero);
  }

  private static void leerHoja(
      Sheet hoja, String pestana, String tipoPestana, LocalDate hoy, List<Fila> filas, List<Descartada> descartadas) {
    int cabecera = -1;
    Map<Integer, Campo> columnas = Map.of();
    for (int r = hoja.getFirstRowNum(); r <= Math.min(hoja.getFirstRowNum() + 5, hoja.getLastRowNum()); r++) {
      Map<Integer, Campo> c = columnas(hoja.getRow(r));
      if (c.containsValue(Campo.NUMERO)) {
        cabecera = r;
        columnas = c;
        break;
      }
    }
    if (cabecera < 0) {
      descartadas.add(new Descartada(pestana, 0, "No se encontró la columna NRO. OFICIO"));
      return;
    }
    int ultima = Math.min(hoja.getLastRowNum(), cabecera + MAX_FILAS);
    for (int r = cabecera + 1; r <= ultima; r++) {
      Row row = hoja.getRow(r);
      if (row == null) {
        continue;
      }
      Map<Campo, Object> v = new EnumMap<>(Campo.class);
      List<String> gestiones = new ArrayList<>();
      for (Map.Entry<Integer, Campo> e : columnas.entrySet()) {
        Object valor = valor(row.getCell(e.getKey()));
        if (valor == null) {
          continue;
        }
        if (e.getValue() == Campo.GESTION) {
          gestiones.add(texto(valor));
        } else {
          v.putIfAbsent(e.getValue(), valor);
        }
      }
      String literal = texto(v.get(Campo.NUMERO));
      if (literal == null) {
        continue;
      }
      int filaExcel = r + 1;
      Optional<CoactivaOficioNumero> numero = CoactivaOficioNumero.leer(literal);
      if (numero.isEmpty()) {
        descartadas.add(new Descartada(pestana, filaExcel, "Número de oficio con formato no reconocido: «%s»".formatted(literal)));
        continue;
      }
      filas.add(fila(pestana, tipoPestana, filaExcel, literal, numero.get(), v, gestiones, hoy));
    }
  }

  private static Fila fila(
      String pestana, String tipoPestana, int filaExcel, String literal, CoactivaOficioNumero numero,
      Map<Campo, Object> v, List<String> gestiones, LocalDate hoy) {
    List<String> motivos = new ArrayList<>();
    if (!tipoEsperado(tipoPestana, numero.tipo())) {
      motivos.add("Número de tipo %s en la pestaña %s".formatted(numero.tipo(), pestana));
    }
    // Proceso: n.º de juicio (uno o varios) o la fecha de la providencia, a veces con «PARTE n».
    Object procesoCelda = v.get(Campo.PROCESO);
    String proceso = procesoCelda instanceof LocalDate d ? d.toString() : texto(procesoCelda);
    List<String> juicios = juicios(procesoCelda instanceof String s ? s : null);
    LocalDate fechaProvidencia = null;
    String parte = null;
    Object fechaCelda = v.containsKey(Campo.FECHA_PROVIDENCIA) ? v.get(Campo.FECHA_PROVIDENCIA) : (juicios.isEmpty() ? procesoCelda : null);
    if (fechaCelda != null) {
      parte = parte(fechaCelda);
      fechaProvidencia = fecha(fechaCelda, "providencia", filaExcel, hoy, motivos);
    }
    LocalDate fechaOficio = fecha(v.get(Campo.FECHA_OFICIO), "oficio", filaExcel, hoy, motivos);
    LocalDate fechaEnvio = fecha(v.get(Campo.FECHA_ENVIO), "envío", filaExcel, hoy, motivos);
    LocalDate respuestaFecha = fecha(v.get(Campo.RESPUESTA_FECHA), "respuesta", filaExcel, hoy, motivos);

    LineaEmbargo linea = null;
    if (v.containsKey(Campo.MONTO) || v.containsKey(Campo.ENTIDAD_FINANCIERA) || v.containsKey(Campo.OFICIO_BANCO)
        || v.containsKey(Campo.CUENTAS) || v.containsKey(Campo.TRANSFERIDO) || !gestiones.isEmpty()) {
      linea =
          new LineaEmbargo(
              monto(v.get(Campo.MONTO), filaExcel, motivos),
              texto(v.get(Campo.ENTIDAD_FINANCIERA)),
              texto(v.get(Campo.OFICIO_BANCO)),
              texto(v.get(Campo.CUENTAS)),
              texto(v.get(Campo.TRAMITE)),
              fechaOficio,
              fechaEnvio,
              siNo(v.get(Campo.TRANSFERIDO)),
              gestiones.isEmpty() ? null : String.join(" · ", gestiones));
    }
    String entidad = texto(v.get(Campo.ENTIDAD_DESTINO));
    if (entidad == null && linea != null) {
      entidad = linea.entidadFinanciera();
    }
    boolean soloNumero =
        procesoCelda == null && fechaProvidencia == null && v.get(Campo.TRAMITE) == null && fechaOficio == null
            && fechaEnvio == null && v.get(Campo.COACTIVADO) == null && v.get(Campo.RESPUESTA_NUMERO) == null
            && linea == null && entidad == null;
    return new Fila(
        pestana, filaExcel, literal.trim(), numero, proceso, juicios, fechaProvidencia, parte,
        texto(v.get(Campo.OBJETIVO)), texto(v.get(Campo.SUCURSAL)), texto(v.get(Campo.PROVINCIA)),
        texto(v.get(Campo.TRAMITE)), fechaOficio, fechaEnvio, texto(v.get(Campo.RESPUESTA_NUMERO)), respuestaFecha,
        texto(v.get(Campo.COACTIVADO)), cedula(v.get(Campo.CEDULA)), entidad, linea, motivos, soloNumero);
  }

  /**
   * Junta las filas en oficios y marca los repetidos. Clave de importación estable: pestaña, número,
   * sucursal y el orden del grupo entre los que comparten esos tres (no el trámite, que se llena después).
   */
  static List<Oficio> agrupar(List<Fila> filas, Map<String, String> tipoPorPestana) {
    Map<String, List<Fila>> grupos = new LinkedHashMap<>();
    for (Fila f : filas) {
      String clave = String.join("|", f.pestana(), f.numero().texto(), normal(f.sucursal()), normal(f.tramite()));
      grupos.computeIfAbsent(clave, k -> new ArrayList<>()).add(f);
    }
    Map<String, Integer> ordinal = new LinkedHashMap<>();
    List<Oficio> oficios = new ArrayList<>();
    for (List<Fila> grupo : grupos.values()) {
      Fila p = grupo.get(0);
      String base = String.join("|", p.pestana(), p.numero().texto(), normal(p.sucursal()));
      int n = ordinal.merge(base, 1, Integer::sum);
      Set<String> juicios = new LinkedHashSet<>();
      List<LineaEmbargo> lineas = new ArrayList<>();
      Set<String> motivos = new LinkedHashSet<>();
      List<Integer> numeros = new ArrayList<>();
      boolean soloNumero = true;
      for (Fila f : grupo) {
        juicios.addAll(f.juicios());
        if (f.linea() != null) {
          if (lineas.contains(f.linea())) {
            motivos.add("Líneas de embargo repetidas (fila %d)".formatted(f.filaExcel()));
          }
          lineas.add(f.linea());
        }
        motivos.addAll(f.motivos());
        numeros.add(f.filaExcel());
        soloNumero &= f.soloNumero();
      }
      oficios.add(
          new Oficio(
              p.pestana(), tipoPorPestana.get(p.pestana()), base + "|" + n, numeros, p.numeroLiteral(), p.numero(),
              p.proceso(), juicios, primera(grupo, Fila::fechaProvidencia), p.parte(), p.objetivo(), p.sucursal(),
              p.provincia(), p.tramite(), primera(grupo, Fila::fechaOficio), primera(grupo, Fila::fechaEnvio),
              p.respuestaNumero(), p.respuestaFecha(), p.coactivado(), p.cedula(), p.entidadDestino(), lineas,
              new ArrayList<>(motivos), soloNumero));
    }
    // El mismo número (tipo, año, secuencial) en más de un oficio: repetido.
    Map<String, List<Oficio>> porNumero = new LinkedHashMap<>();
    for (Oficio o : oficios) {
      porNumero
          .computeIfAbsent("%s|%d|%d".formatted(o.numero().tipo(), o.numero().anio(), o.numero().secuencial()), k -> new ArrayList<>())
          .add(o);
    }
    for (List<Oficio> mismos : porNumero.values()) {
      if (mismos.size() > 1) {
        String donde =
            String.join(
                ", ", mismos.stream().map(o -> "%s fila %d".formatted(o.pestana(), o.filas().get(0))).toList());
        for (Oficio o : mismos) {
          o.motivos().add("Número repetido en la matriz (%s)".formatted(donde));
        }
      }
    }
    return oficios;
  }

  private static <T> T primera(List<Fila> grupo, java.util.function.Function<Fila, T> campo) {
    return grupo.stream().map(campo).filter(java.util.Objects::nonNull).findFirst().orElse(null);
  }

  // ---------------------------------------------------------------------------------------------
  // Cabeceras y celdas
  // ---------------------------------------------------------------------------------------------

  static Map<Integer, Campo> columnas(Row row) {
    Map<Integer, Campo> mapa = new LinkedHashMap<>();
    if (row == null) {
      return mapa;
    }
    // Las gestiones de EMBARGOS siguen en hasta 4 columnas sin título a la derecha de «GESTIONES».
    int gestionSinTitulo = 0;
    for (int c = 0; c < 60; c++) {
      Object v = valor(row.getCell(c));
      String h = v == null ? "" : normal(v.toString());
      Campo campo = campo(h);
      if (campo == Campo.GESTION) {
        gestionSinTitulo = 4;
      } else if (campo == null && h.isEmpty() && gestionSinTitulo > 0) {
        campo = Campo.GESTION;
        gestionSinTitulo--;
      } else {
        gestionSinTitulo = 0;
      }
      if (campo != null && (campo == Campo.GESTION || !mapa.containsValue(campo))) {
        mapa.put(c, campo);
      }
    }
    return mapa;
  }

  static Campo campo(String h) {
    if (h.isEmpty()) return null;
    if (h.equals("NRO. OFICIO") || h.equals("NRO OFICIO") || h.equals("N. OFICIO")) return Campo.NUMERO;
    if (h.startsWith("NRO. OFICIO RECIBIDO") || h.startsWith("NRO OFICIO RECIBIDO")) return Campo.RESPUESTA_NUMERO;
    if (h.startsWith("FECHA RESPUESTA") || h.startsWith("FECHA DE RESPUESTA")) return Campo.RESPUESTA_FECHA;
    if (h.contains("PROCESO")) return Campo.PROCESO;
    if (h.contains("FECHA PROVIDENCIA") || h.contains("FECHA DE PROVIDENCIA")) return Campo.FECHA_PROVIDENCIA;
    if (h.startsWith("OBJETIVO")) return Campo.OBJETIVO;
    if (h.equals("SUCURSAL") || h.equals("UEC") || h.equals("OFICINA")) return Campo.SUCURSAL;
    if (h.equals("PROVINCIA")) return Campo.PROVINCIA;
    if (h.contains("TRAMITE")) return Campo.TRAMITE;
    if (h.startsWith("FECHA DE OFICIO") || h.startsWith("FECHA OFICIO")) return Campo.FECHA_OFICIO;
    // EBI solo trae «FECHA DE RECIBIDO»: es la fecha en que la entidad recibió el oficio (columna AA).
    if (h.startsWith("FECHA DE ENVIO") || h.startsWith("FECHA ENVIO") || h.startsWith("FECHA DE RECIBIDO")) {
      return Campo.FECHA_ENVIO;
    }
    if (h.equals("COACTIVADO")) return Campo.COACTIVADO;
    if (h.startsWith("CEDULA")) return Campo.CEDULA;
    if (h.startsWith("INSTITUCION FINANCIERA") || h.startsWith("ENTIDAD A LA QUE")) return Campo.ENTIDAD_DESTINO;
    if (h.startsWith("MONTO")) return Campo.MONTO;
    if (h.equals("ENTIDAD FINANCIERA")) return Campo.ENTIDAD_FINANCIERA;
    if (h.equals("NUMERO DE OFICIO") || h.equals("NRO. DE OFICIO")) return Campo.OFICIO_BANCO;
    if (h.startsWith("NUMERO DE CUENTA")) return Campo.CUENTAS;
    if (h.startsWith("FUERON TRANSFERIDOS")) return Campo.TRANSFERIDO;
    if (h.startsWith("GESTION")) return Campo.GESTION;
    return null;
  }

  /** Valor de la celda: {@link LocalDate}, texto, o número como texto sin «.0». */
  static Object valor(Cell cell) {
    if (cell == null) {
      return null;
    }
    CellType tipo = cell.getCellType() == CellType.FORMULA ? cell.getCachedFormulaResultType() : cell.getCellType();
    return switch (tipo) {
      case NUMERIC -> DateUtil.isCellDateFormatted(cell)
          ? cell.getLocalDateTimeCellValue().toLocalDate()
          : BigDecimal.valueOf(cell.getNumericCellValue()).stripTrailingZeros().toPlainString();
      case STRING -> {
        String s = cell.getStringCellValue().replace(' ', ' ').trim();
        yield s.isEmpty() ? null : s;
      }
      case BOOLEAN -> cell.getBooleanCellValue() ? "SI" : "NO";
      default -> null;
    };
  }

  static String texto(Object v) {
    if (v == null) {
      return null;
    }
    String s = (v instanceof LocalDate d ? d.toString() : v.toString()).replaceAll("\\s+", " ").trim();
    return s.isEmpty() ? null : s;
  }

  static List<String> juicios(String texto) {
    List<String> lista = new ArrayList<>();
    if (texto == null) {
      return lista;
    }
    Matcher m = JUICIO.matcher(texto);
    while (m.find()) {
      String j = CoactivaTexto.normalizarJuicio(m.group());
      if (j != null && !lista.contains(j)) {
        lista.add(j);
      }
    }
    return lista;
  }

  static String parte(Object v) {
    if (!(v instanceof String s)) {
      return null;
    }
    Matcher m = PARTE.matcher(s);
    return m.find() ? "PARTE " + Integer.parseInt(m.group(1)) : null;
  }

  /**
   * Fecha de una celda: fecha de Excel o texto ({@code 27/1/2026}, {@code 22/01/26 PARTE 1},
   * {@code 01 de octubre del 2026}). Ilegible o futura: null o la fecha, y un motivo de revisión.
   */
  static LocalDate fecha(Object v, String que, int filaExcel, LocalDate hoy, List<String> motivos) {
    if (v == null) {
      return null;
    }
    LocalDate f;
    if (v instanceof LocalDate d) {
      f = d;
    } else {
      String s = PARTE.matcher(v.toString()).replaceAll(" ").trim();
      f = s.isEmpty() ? null : serialExcel(s).orElseGet(() -> CoactivaFechaTexto.interpretar(s).orElse(null));
      if (f == null) {
        if (!s.isEmpty()) {
          motivos.add("Fecha de %s ilegible (fila %d): «%s»".formatted(que, filaExcel, CoactivaOficio.recortar(s, 40)));
        }
        return null;
      }
    }
    if (hoy != null && f.isAfter(hoy)) {
      motivos.add("Fecha de %s futura (fila %d): %s".formatted(que, filaExcel, f));
    } else if (f.getYear() < 2000) {
      motivos.add("Fecha de %s fuera de rango (fila %d): %s".formatted(que, filaExcel, f));
    }
    return f;
  }

  /** Fecha de Excel guardada como número sin formato (46205 = 02/07/2026), solo entre 2000 y 2100. */
  static Optional<LocalDate> serialExcel(String s) {
    if (!s.matches("\\d{5}")) {
      return Optional.empty();
    }
    int n = Integer.parseInt(s);
    if (n < 36526 || n > 73051) {
      return Optional.empty();
    }
    return Optional.of(DateUtil.getLocalDateTime(n).toLocalDate());
  }

  private static BigDecimal monto(Object v, int filaExcel, List<String> motivos) {
    String s = texto(v);
    if (s == null) {
      return null;
    }
    try {
      return new BigDecimal(s.replace("$", "").replace(",", "").trim()).setScale(2, java.math.RoundingMode.HALF_UP);
    } catch (NumberFormatException ex) {
      motivos.add("Monto ilegible (fila %d)".formatted(filaExcel));
      return null;
    }
  }

  private static Boolean siNo(Object v) {
    String s = normal(texto(v));
    if (s.startsWith("SI")) return Boolean.TRUE;
    if (s.startsWith("NO")) return Boolean.FALSE;
    return null;
  }

  /** Cédula de 10 dígitos: Excel la guarda como número y se come el cero inicial. */
  static String cedula(Object v) {
    String s = texto(v);
    if (s == null) {
      return null;
    }
    String digitos = s.replaceAll("\\D", "");
    if (digitos.length() == 9 || digitos.length() == 12) {
      digitos = "0" + digitos;
    }
    return digitos.isEmpty() ? null : CoactivaOficio.recortar(digitos, 20);
  }

  /** Mayúsculas, sin tildes y con espacios simples. */
  static String normal(String s) {
    if (s == null) {
      return "";
    }
    String sinTildes = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    return sinTildes.toUpperCase(Locale.ROOT).replaceAll("\\s+", " ").trim();
  }
}
