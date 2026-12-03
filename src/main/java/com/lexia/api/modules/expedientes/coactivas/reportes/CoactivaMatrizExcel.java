package com.lexia.api.modules.expedientes.coactivas.reportes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFSheet;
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

  static final int COL_OPERACION = 0;
  static final int COL_OFICINA = 2;
  static final int COL_UEC = 3;
  static final int COL_CLIENTE = 4;
  static final int COL_DELEGADO = 5;
  static final int COL_ABOGADO = 6;
  static final int COL_JUICIO = 9;
  static final int COL_ETAPA = 10;
  static final int COL_ULTIMA_ACTUACION = 11;
  static final int COL_CITACION = 13;
  static final int COL_PROVIDENCIA_MEDIDAS = 14;
  static final int COL_CONVENIO = 37;
  /** Último campo del banco ({@code FECHA DE PROVIDENCIA DE SUSPENSIÓN}); hasta aquí se rellena con NO. */
  static final int COL_ULTIMA_BANCO_CON_NO = 41;
  static final int COL_OBSERVACIONES = 42;
  static final int COL_ETAPA_ANTERIOR = 43;
  static final int COL_FECHA_CAMBIO_ETAPA = 44;

  /** Una fila de BASE GENERAL con lo que Lexia conoce del juicio. */
  record Fila(
      String operacion,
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
      LocalDate fechaCambioEtapa) {}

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
    try (XSSFWorkbook wb = new XSSFWorkbook(plantilla);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      XSSFSheet hoja = requerir(wb, HOJA);
      Row modelo = hoja.getRow(PRIMERA_FILA);
      CellStyle[] estilos = new CellStyle[COLUMNAS];
      for (int c = 0; c < COLUMNAS; c++) {
        Cell celda = modelo == null ? null : modelo.getCell(c);
        estilos[c] = celda == null ? null : celda.getCellStyle();
      }
      CellStyle fecha = estiloFecha(wb, estilos[COL_ULTIMA_ACTUACION]);

      for (int i = 0; i < filas.size(); i++) {
        Row row = fila(hoja, PRIMERA_FILA + i);
        if (modelo != null) {
          row.setHeight(modelo.getHeight());
        }
        Object[] valores = valores(filas.get(i));
        for (int c = 0; c < COLUMNAS; c++) {
          Cell cell = row.getCell(c) != null ? row.getCell(c) : row.createCell(c);
          Object valor = valores[c];
          cell.setCellStyle(valor instanceof LocalDate ? fecha : estilos[c]);
          escribir(cell, valor);
        }
      }
      int ultima = PRIMERA_FILA + Math.max(filas.size(), 1) - 1;
      hoja.setAutoFilter(new CellRangeAddress(PRIMERA_FILA - 1, ultima, 0, COLUMNAS - 1));
      hoja.createFreezePane(1, PRIMERA_FILA);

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

  static Object[] valores(Fila f) {
    Object[] v = new Object[COLUMNAS];
    v[COL_OPERACION] = f.operacion();
    v[COL_OFICINA] = f.oficina();
    v[COL_UEC] = f.uec();
    v[COL_CLIENTE] = f.cliente();
    v[COL_DELEGADO] = f.delegado();
    v[COL_ABOGADO] = f.abogado();
    v[COL_JUICIO] = f.juicio();
    v[COL_ETAPA] = f.etapa();
    v[COL_ULTIMA_ACTUACION] = f.ultimaActuacion();
    v[COL_CITACION] = f.citacion();
    v[COL_PROVIDENCIA_MEDIDAS] = f.providenciaMedidas();
    v[COL_CONVENIO] = f.convenio() ? "SI" : NO;
    for (int c = COL_ETAPA; c <= COL_ULTIMA_BANCO_CON_NO; c++) {
      if (v[c] == null) {
        v[c] = NO;
      }
    }
    v[COL_OBSERVACIONES] = f.observaciones();
    v[COL_ETAPA_ANTERIOR] = f.etapaAnterior();
    v[COL_FECHA_CAMBIO_ETAPA] = f.fechaCambioEtapa();
    return v;
  }

  /** Texto siempre como String: operación, juicio y cédula conservan los ceros a la izquierda. */
  private static void escribir(Cell cell, Object valor) {
    if (valor == null) {
      cell.setBlank();
    } else if (valor instanceof LocalDate f) {
      cell.setCellValue(f);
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
