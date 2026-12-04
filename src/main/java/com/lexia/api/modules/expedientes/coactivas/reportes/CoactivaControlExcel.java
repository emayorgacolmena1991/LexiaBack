package com.lexia.api.modules.expedientes.coactivas.reportes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Control de juicios con el formato de las abogadas (pestaña DAULE de la base de Guayas): una hoja
 * por unidad de ejecución coactiva, cabecera en las filas 1-2 y datos desde la 3.
 */
final class CoactivaControlExcel {

  static final String PLANTILLA = "templates/coactivas/matriz/CONTROL_JUICIOS.xlsx";
  static final String HOJA_BASE = "CONTROL";
  static final int PRIMERA_FILA = 2;
  static final int COLUMNAS = 42;
  static final String SIN_PERSONA = "-";

  static final int COL_SUCURSAL = 1;
  static final int COL_JUICIO = 4;
  static final int COL_COACTIVADO = 5;
  static final int COL_CODEUDOR = 7;
  static final int COL_NOT_OPI_COACTIVADO = 22;
  static final int COL_ACCION = 32;
  static final int COL_ULTIMA_ACTUACION = 35;

  /** Una fila de la hoja de una unidad coactiva. */
  record Fila(
      int item,
      String sucursal,
      String operacion,
      String juicio,
      String coactivado,
      String cedulaCoactivado,
      String codeudor,
      String cedulaCodeudor,
      String garante1,
      String cedulaGarante1,
      String garante2,
      String cedulaGarante2,
      BigDecimal cuantiaInicial,
      String notRpvDeudor,
      String notRpvCodeudor,
      String notRpvGarante1,
      String notRpvGarante2,
      String notOpiCoactivado,
      String notOpiCodeudor,
      String notOpiGarante1,
      String notOpiGarante2,
      String medidas,
      String correos,
      String observaciones,
      String convenio,
      String accion,
      LocalDate ultimaActuacion) {}

  record Hoja(String uec, List<Fila> filas) {}

  private CoactivaControlExcel() {}

  static byte[] generar(InputStream plantilla, List<Hoja> hojas) throws IOException {
    try (XSSFWorkbook wb = new XSSFWorkbook(plantilla);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      int base = wb.getSheetIndex(HOJA_BASE);
      if (base < 0) {
        throw new IllegalStateException("La plantilla no tiene la hoja " + HOJA_BASE);
      }
      XSSFSheet modeloHoja = wb.getSheetAt(base);
      Row modelo = modeloHoja.getRow(PRIMERA_FILA);
      CellStyle[] estilos = new CellStyle[COLUMNAS];
      for (int c = 0; c < COLUMNAS; c++) {
        Cell celda = modelo == null ? null : modelo.getCell(c);
        estilos[c] = celda == null ? null : celda.getCellStyle();
      }
      CellStyle fecha = wb.createCellStyle();
      if (estilos[COL_ULTIMA_ACTUACION] != null) {
        fecha.cloneStyleFrom(estilos[COL_ULTIMA_ACTUACION]);
      }
      fecha.setDataFormat(wb.createDataFormat().getFormat("dd-mm-yyyy"));

      Set<String> usados = new HashSet<>();
      for (Hoja h : hojas) {
        XSSFSheet hoja = wb.cloneSheet(base, nombreHoja(h.uec(), usados));
        for (int i = 0; i < h.filas().size(); i++) {
          Row row = hoja.getRow(PRIMERA_FILA + i) != null ? hoja.getRow(PRIMERA_FILA + i) : hoja.createRow(PRIMERA_FILA + i);
          if (modelo != null) {
            row.setHeight(modelo.getHeight());
          }
          Object[] valores = valores(h.filas().get(i));
          for (int c = 0; c < COLUMNAS; c++) {
            Cell cell = row.getCell(c) != null ? row.getCell(c) : row.createCell(c);
            Object v = valores[c];
            if (v instanceof LocalDate) {
              cell.setCellStyle(fecha);
            } else if (estilos[c] != null) {
              cell.setCellStyle(estilos[c]);
            }
            escribir(cell, v);
          }
        }
        int ultima = PRIMERA_FILA + Math.max(h.filas().size(), 1) - 1;
        hoja.setAutoFilter(new CellRangeAddress(1, ultima, 0, COLUMNAS - 1));
        hoja.createFreezePane(0, PRIMERA_FILA);
      }
      if (hojas.isEmpty()) {
        wb.setSheetName(base, "SIN DATOS");
      } else {
        wb.removeSheetAt(base);
      }
      wb.setActiveSheet(0);
      wb.setSelectedTab(0);
      wb.write(out);
      return out.toByteArray();
    }
  }

  /**
   * Columnas de la pestaña DAULE. Vacías porque Lexia aún no las guarda: observación de tareas (C),
   * deuda total y en letras, fechas de RPV y OPI, embargo, correo DATA WEB, control de providencias,
   * descripción de la última actuación, trámites SB/SEPS, oficios ATM/MDT y vehículos.
   */
  static Object[] valores(Fila f) {
    Object[] v = new Object[COLUMNAS];
    v[0] = f.item();
    v[COL_SUCURSAL] = f.sucursal();
    v[3] = f.operacion();
    v[COL_JUICIO] = f.juicio();
    v[COL_COACTIVADO] = f.coactivado();
    v[6] = f.cedulaCoactivado();
    v[COL_CODEUDOR] = persona(f.codeudor());
    v[8] = persona(f.cedulaCodeudor(), f.codeudor());
    v[9] = persona(f.garante1());
    v[10] = persona(f.cedulaGarante1(), f.garante1());
    v[11] = persona(f.garante2());
    v[12] = persona(f.cedulaGarante2(), f.garante2());
    v[13] = f.cuantiaInicial();
    v[17] = f.notRpvDeudor();
    v[18] = f.notRpvCodeudor();
    v[19] = f.notRpvGarante1();
    v[20] = f.notRpvGarante2();
    v[COL_NOT_OPI_COACTIVADO] = f.notOpiCoactivado();
    v[23] = f.notOpiCodeudor();
    v[24] = f.notOpiGarante1();
    v[25] = f.notOpiGarante2();
    v[26] = f.medidas();
    v[28] = f.correos();
    v[30] = f.observaciones();
    v[31] = f.convenio();
    v[COL_ACCION] = f.accion();
    v[COL_ULTIMA_ACTUACION] = f.ultimaActuacion();
    return v;
  }

  /** Como en la base de las abogadas: «-» cuando el juicio no tiene esa persona. */
  private static String persona(String nombre) {
    return nombre == null ? SIN_PERSONA : nombre;
  }

  private static String persona(String cedula, String nombre) {
    if (nombre == null) {
      return SIN_PERSONA;
    }
    return cedula;
  }

  /** «GUAYAQUIL 1 - DATOS JUICIOS COA», máximo 31 caracteres y sin repetir. */
  static String nombreHoja(String uec, Set<String> usados) {
    String limpio =
        (uec == null || uec.isBlank() ? "SIN UEC" : uec.trim().toUpperCase(Locale.ROOT))
            .replaceAll("[:\\\\/?*\\[\\]]", " ")
            .replaceAll("\\s+", " ");
    String nombre = (limpio + " - DATOS JUICIOS COA");
    nombre = nombre.length() > 31 ? limpio.substring(0, Math.min(limpio.length(), 31)) : nombre;
    String unico = nombre;
    for (int i = 2; !usados.add(unico.toUpperCase(Locale.ROOT)); i++) {
      String sufijo = " (" + i + ")";
      unico = nombre.substring(0, Math.min(nombre.length(), 31 - sufijo.length())) + sufijo;
    }
    return unico;
  }

  private static void escribir(Cell cell, Object valor) {
    if (valor == null) {
      cell.setBlank();
    } else if (valor instanceof LocalDate d) {
      cell.setCellValue(d);
    } else if (valor instanceof BigDecimal n) {
      cell.setCellValue(n.doubleValue());
    } else if (valor instanceof Integer n) {
      cell.setCellValue(n);
    } else {
      cell.setCellValue(valor.toString());
    }
  }
}
