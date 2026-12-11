package com.lexia.api.modules.expedientes.coactivas.reportes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.ClientAnchor;
import org.apache.poi.ss.usermodel.Comment;
import org.apache.poi.ss.usermodel.CreationHelper;
import org.apache.poi.ss.usermodel.Drawing;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Rellena una copia en memoria de la plantilla del informe mensual de Banecuador (hoja
 * {@code BASE GENERAL}, cabecera en las filas 1-3, datos desde la 4) y la hoja de intervinientes.
 *
 * <p>Regla del banco: en el bloque de detalle (A-I) lo que no se sabe queda vacío; desde la etapa
 * procesal hasta el convenio (K-AP) lo que no hay se escribe {@code NO}.
 */
final class CoactivaMatrizExcel {

  static final String PLANTILLA = "templates/coactivas/matriz/INFORME_MENSUAL.xlsx";
  static final String HOJA = "BASE GENERAL";
  static final String HOJA_INTERVINIENTES = "INTERVINIENTES";
  static final String NO = "NO";

  /** Fila 4 de Excel: primera de datos y modelo de estilo. */
  static final int PRIMERA_FILA = 3;
  static final int COLUMNAS = 45;
  /** Columnas del informe que pide el banco (A-AQ); AR y AS son de control de Lexia. */
  static final int COLUMNAS_BANCO = 43;

  static final int COL_OPERACION = 0;
  static final int COL_ZONAL = 1;
  static final int COL_OFICINA = 2;
  static final int COL_UEC = 3;
  static final int COL_CLIENTE = 4;
  static final int COL_DELEGADO = 5;
  static final int COL_ABOGADO = 6;
  static final int COL_JUICIO = 9;
  static final int COL_ETAPA = 10;
  static final int COL_ULTIMA_ACTUACION = 11;
  static final int COL_AUTO_PAGO = 12;
  static final int COL_CITACION = 13;
  static final int COL_PROVIDENCIA_MEDIDAS = 14;
  /** P-AC: oficios (SB, SEPS, ANT/ATM/EMOV/CTE y Registro de la Propiedad). */
  static final int COL_PRIMERA_OFICIO = 15;
  static final int COL_ULTIMA_OFICIO = 28;
  static final int COL_CONVENIO = 37;
  static final int COL_FECHA_CONVENIO = 38;
  static final int COL_RESOLUCION_CONVENIO = 39;
  static final int COL_CUOTAS_CONVENIO = 40;
  /** Último campo del banco ({@code FECHA DE PROVIDENCIA DE SUSPENSIÓN}); hasta aquí se rellena con NO. */
  static final int COL_ULTIMA_BANCO_CON_NO = 41;
  static final int COL_OBSERVACIONES = 42;
  static final int COL_ETAPA_ANTERIOR = 43;
  static final int COL_FECHA_CAMBIO_ETAPA = 44;

  /** Comentario de las celdas que vienen del análisis de IA y la abogada no ha confirmado. */
  static final String NOTA_IA = "Sugerido por IA, sin confirmar";
  /** Comentario de los oficios sugeridos (P-AC) que la abogada no ha confirmado. */
  static final String NOTA_SUGERIDO = "Sugerido, sin confirmar";

  /**
   * Una fila de BASE GENERAL con lo que Lexia conoce del juicio. Los campos {@code Object} son una
   * fecha ({@link LocalDate}) o el texto literal si no se pudo interpretar. {@code columnasIa} son las
   * columnas cuyo valor salió del análisis de IA.
   */
  record Fila(
      String operacion,
      Object zonal,
      String oficina,
      String uec,
      String cliente,
      String delegado,
      String abogado,
      String juicio,
      String etapa,
      LocalDate ultimaActuacion,
      LocalDate citacion,
      LocalDate providenciaMedidas,
      boolean convenio,
      String observaciones,
      String etapaAnterior,
      LocalDate fechaCambioEtapa,
      Object autoPago,
      Object fechaConvenio,
      Object resolucionConvenio,
      Object cuotasConvenio,
      Set<Integer> columnasIa,
      Map<Integer, Object> oficios) {

    /**
     * Columnas P-AC desde los oficios. {@code oficios} null = foto guardada antes de los oficios: P-AC
     * quedan vacíos y la pantalla pide actualizar la oficina. Mapa vacío = se consultaron los oficios y
     * el juicio no tiene ninguno: P-AC en NO.
     */
    Fila(
        String operacion, Object zonal, String oficina, String uec, String cliente, String delegado, String abogado,
        String juicio, String etapa, LocalDate ultimaActuacion, LocalDate citacion, LocalDate providenciaMedidas,
        boolean convenio, String observaciones, String etapaAnterior, LocalDate fechaCambioEtapa, Object autoPago,
        Object fechaConvenio, Object resolucionConvenio, Object cuotasConvenio, Set<Integer> columnasIa) {
      this(
          operacion, zonal, oficina, uec, cliente, delegado, abogado, juicio, etapa, ultimaActuacion, citacion,
          providenciaMedidas, convenio, observaciones, etapaAnterior, fechaCambioEtapa, autoPago, fechaConvenio,
          resolucionConvenio, cuotasConvenio, columnasIa, Map.of());
    }
  }

  /** Una persona del juicio en la hoja INTERVINIENTES. */
  record Interviniente(
      String juicio,
      String operacion,
      String rol,
      String nombre,
      String identificacion,
      String correos,
      String telefono,
      String fechasOpi,
      String medios,
      boolean notificadoOpi) {}

  private CoactivaMatrizExcel() {}

  static byte[] generar(InputStream plantilla, List<Fila> filas, List<Interviniente> intervinientes)
      throws IOException {
    return generar(plantilla, filas, intervinientes, false);
  }

  /**
   * Informe oficial para el delegado: solo las 43 columnas del banco (sin AR/AS) y sin la hoja de
   * intervinientes, porque el informe lleva solo al deudor principal.
   */
  static byte[] generarOficial(InputStream plantilla, List<Fila> filas) throws IOException {
    return generar(plantilla, filas, List.of(), true);
  }

  private static byte[] generar(
      InputStream plantilla, List<Fila> filas, List<Interviniente> intervinientes, boolean oficial)
      throws IOException {
    try (XSSFWorkbook wb = new XSSFWorkbook(plantilla);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      XSSFSheet hoja = requerir(wb, HOJA);
      int ancho = oficial ? COLUMNAS_BANCO : COLUMNAS;
      if (oficial) {
        quitarControlLexia(hoja);
        wb.removeSheetAt(wb.getSheetIndex(requerir(wb, HOJA_INTERVINIENTES)));
      }
      visibles(hoja);
      Row modelo = hoja.getRow(PRIMERA_FILA);
      short alto = altoDeDatos(hoja, modelo);
      CellStyle[] estilos = new CellStyle[COLUMNAS];
      for (int c = 0; c < COLUMNAS; c++) {
        Cell celda = modelo == null ? null : modelo.getCell(c);
        estilos[c] = celda == null ? null : celda.getCellStyle();
      }
      CellStyle fecha = estiloFecha(wb, estilos[COL_ULTIMA_ACTUACION]);
      Map<CellStyle, CellStyle> amarillos = new HashMap<>();
      Drawing<?> dibujo = hoja.createDrawingPatriarch();
      CreationHelper ayuda = wb.getCreationHelper();

      for (int i = 0; i < filas.size(); i++) {
        Row row = fila(hoja, PRIMERA_FILA + i);
        row.setZeroHeight(false);
        row.setHeight(alto);
        Fila fila = filas.get(i);
        Object[] valores = valores(fila);
        for (int c = 0; c < ancho; c++) {
          Cell cell = row.getCell(c) != null ? row.getCell(c) : row.createCell(c);
          Object valor = valores[c];
          CellStyle estilo = valor instanceof LocalDate ? fecha : estilos[c];
          boolean deIa = fila.columnasIa().contains(c) && valor != null && !NO.equals(valor);
          if (deIa) {
            estilo = amarillos.computeIfAbsent(estilo, base -> amarillo(wb, base));
            comentar(dibujo, ayuda, cell, c >= COL_PRIMERA_OFICIO && c <= COL_ULTIMA_OFICIO ? NOTA_SUGERIDO : NOTA_IA);
          }
          cell.setCellStyle(estilo);
          escribir(cell, valor);
        }
      }
      int ultima = PRIMERA_FILA + Math.max(filas.size(), 1) - 1;
      hoja.setAutoFilter(new CellRangeAddress(PRIMERA_FILA - 1, ultima, 0, ancho - 1));
      sinCriteriosDeFiltro(hoja);
      hoja.createFreezePane(1, PRIMERA_FILA);
      if (oficial) {
        wb.write(out);
        return out.toByteArray();
      }

      XSSFSheet personas = requerir(wb, HOJA_INTERVINIENTES);
      for (int i = 0; i < intervinientes.size(); i++) {
        Interviniente p = intervinientes.get(i);
        Row row = fila(personas, 1 + i);
        Object[] valores = {
          p.juicio(), p.operacion(), p.rol(), p.nombre(), p.identificacion(), p.correos(),
          p.telefono(), p.fechasOpi(), p.medios(), p.notificadoOpi() ? "SI" : NO
        };
        for (int c = 0; c < valores.length; c++) {
          escribir(row.createCell(c), valores[c]);
        }
      }
      if (!intervinientes.isEmpty()) {
        personas.setAutoFilter(new CellRangeAddress(0, intervinientes.size(), 0, 9));
      }

      wb.write(out);
      return out.toByteArray();
    }
  }

  /**
   * La plantilla puede traer filas de datos ocultas o a altura 0 (y el alto de la fila modelo lo
   * heredaban todas las filas escritas, quedando invisibles). Se muestran todas desde la primera de datos.
   */
  private static void visibles(XSSFSheet hoja) {
    for (int r = PRIMERA_FILA; r <= hoja.getLastRowNum(); r++) {
      Row row = hoja.getRow(r);
      if (row != null) {
        row.setZeroHeight(false);
      }
    }
  }

  /** Alto de las filas de datos: el de la fila modelo si es visible; si no, el alto por defecto de la hoja. */
  private static short altoDeDatos(XSSFSheet hoja, Row modelo) {
    if (modelo == null || modelo.getZeroHeight() || modelo.getHeight() <= 0) {
      return hoja.getDefaultRowHeight();
    }
    return modelo.getHeight();
  }

  /** El autofiltro queda abierto: sin criterios de columna ni orden heredados de la plantilla. */
  private static void sinCriteriosDeFiltro(XSSFSheet hoja) {
    var filtro = hoja.getCTWorksheet().getAutoFilter();
    while (filtro.sizeOfFilterColumnArray() > 0) {
      filtro.removeFilterColumn(0);
    }
    if (filtro.isSetSortState()) {
      filtro.unsetSortState();
    }
  }

  /** Borra AR y AS de la cabecera (bloque CONTROL LEXIA) y de la fila modelo. */
  private static void quitarControlLexia(XSSFSheet hoja) {
    for (int i = hoja.getNumMergedRegions() - 1; i >= 0; i--) {
      if (hoja.getMergedRegion(i).getFirstColumn() >= COLUMNAS_BANCO) {
        hoja.removeMergedRegion(i);
      }
    }
    for (int r = 0; r <= PRIMERA_FILA; r++) {
      Row row = hoja.getRow(r);
      if (row == null) {
        continue;
      }
      for (int c = COLUMNAS_BANCO; c < COLUMNAS; c++) {
        Cell cell = row.getCell(c);
        if (cell != null) {
          row.removeCell(cell);
        }
      }
    }
  }

  static Object[] valores(Fila f) {
    Object[] v = new Object[COLUMNAS];
    v[COL_OPERACION] = f.operacion();
    v[COL_ZONAL] = f.zonal();
    v[COL_OFICINA] = f.oficina();
    v[COL_UEC] = f.uec();
    v[COL_CLIENTE] = f.cliente();
    v[COL_DELEGADO] = f.delegado();
    v[COL_ABOGADO] = f.abogado();
    v[COL_JUICIO] = f.juicio();
    v[COL_ETAPA] = f.etapa();
    v[COL_ULTIMA_ACTUACION] = f.ultimaActuacion();
    v[COL_AUTO_PAGO] = f.autoPago();
    v[COL_CITACION] = f.citacion();
    v[COL_PROVIDENCIA_MEDIDAS] = f.providenciaMedidas();
    v[COL_CONVENIO] = f.convenio() ? "SI" : NO;
    v[COL_FECHA_CONVENIO] = f.fechaConvenio();
    v[COL_RESOLUCION_CONVENIO] = f.resolucionConvenio();
    v[COL_CUOTAS_CONVENIO] = f.cuotasConvenio();
    // P-AC: oficios SB, SEPS, tránsito y Registro de la Propiedad.
    if (f.oficios() != null) {
      f.oficios().forEach((col, valor) -> {
        if (col >= COL_PRIMERA_OFICIO && col <= COL_ULTIMA_OFICIO) {
          v[col] = valor;
        }
      });
    }
    for (int c = COL_ETAPA; c <= COL_ULTIMA_BANCO_CON_NO; c++) {
      boolean sinConsultar = f.oficios() == null && c >= COL_PRIMERA_OFICIO && c <= COL_ULTIMA_OFICIO;
      if (v[c] == null && !sinConsultar) {
        v[c] = NO;
      }
    }
    v[COL_OBSERVACIONES] = f.observaciones();
    v[COL_ETAPA_ANTERIOR] = f.etapaAnterior();
    v[COL_FECHA_CAMBIO_ETAPA] = f.fechaCambioEtapa();
    return v;
  }

  private static CellStyle amarillo(XSSFWorkbook wb, CellStyle base) {
    XSSFCellStyle estilo = wb.createCellStyle();
    if (base != null) {
      estilo.cloneStyleFrom(base);
    }
    estilo.setFillForegroundColor(new XSSFColor(new byte[] {(byte) 0xFF, (byte) 0xFF, 0x00}, null));
    estilo.setFillPattern(FillPatternType.SOLID_FOREGROUND);
    return estilo;
  }

  private static void comentar(Drawing<?> dibujo, CreationHelper ayuda, Cell cell, String nota) {
    ClientAnchor ancla = ayuda.createClientAnchor();
    ancla.setCol1(cell.getColumnIndex());
    ancla.setCol2(cell.getColumnIndex() + 3);
    ancla.setRow1(cell.getRowIndex());
    ancla.setRow2(cell.getRowIndex() + 2);
    Comment comentario = dibujo.createCellComment(ancla);
    comentario.setString(ayuda.createRichTextString(nota));
    comentario.setAuthor("Lexia");
    cell.setCellComment(comentario);
  }

  /** Texto siempre como String: operación, juicio y cédula conservan los ceros a la izquierda. */
  private static void escribir(Cell cell, Object valor) {
    if (valor == null) {
      cell.setBlank();
    } else if (valor instanceof LocalDate f) {
      cell.setCellValue(f);
    } else if (valor instanceof Integer n) {
      cell.setCellValue(n);
    } else {
      cell.setCellValue(valor.toString());
    }
  }

  private static CellStyle estiloFecha(XSSFWorkbook wb, CellStyle base) {
    CellStyle estilo = wb.createCellStyle();
    if (base != null) {
      estilo.cloneStyleFrom(base);
    }
    estilo.setDataFormat(wb.createDataFormat().getFormat("dd/mm/yyyy"));
    return estilo;
  }

  private static Row fila(XSSFSheet hoja, int r) {
    return hoja.getRow(r) != null ? hoja.getRow(r) : hoja.createRow(r);
  }

  private static XSSFSheet requerir(XSSFWorkbook wb, String nombre) {
    XSSFSheet hoja = wb.getSheet(nombre);
    if (hoja == null) {
      throw new IllegalStateException("La plantilla no tiene la hoja " + nombre);
    }
    return hoja;
  }
}
