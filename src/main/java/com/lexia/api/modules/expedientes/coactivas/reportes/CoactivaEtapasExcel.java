package com.lexia.api.modules.expedientes.coactivas.reportes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.TextStyle;
import java.util.List;
import java.util.Locale;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Informe de etapas procesales con el formato de Banecuador: cabecera en las filas 1-2 (la fila 1
 * nombra los dos meses que se comparan), datos desde la 3, que también es el modelo de estilo.
 */
final class CoactivaEtapasExcel {

  static final String PLANTILLA = "templates/coactivas/matriz/ETAPAS_PROCESALES.xlsx";
  static final String HOJA = "ETAPAS PROCESALES";
  static final int PRIMERA_FILA = 2;
  static final int COLUMNAS = 19;

  static final int COL_REGISTRADA = 12;
  static final int COL_ACTUALIZADA = 15;
  static final int COL_FECHA_ACTUALIZADA = 16;

  private static final Locale ES = Locale.forLanguageTag("es-EC");

  record Fila(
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
      String sae) {}

  private CoactivaEtapasExcel() {}

  static byte[] generar(InputStream plantilla, YearMonth registrada, YearMonth actualizada, List<Fila> filas)
      throws IOException {
    try (XSSFWorkbook wb = new XSSFWorkbook(plantilla);
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      XSSFSheet hoja = wb.getSheet(HOJA);
      if (hoja == null) {
        throw new IllegalStateException("La plantilla no tiene la hoja " + HOJA);
      }
      titulo(hoja.getRow(0).getCell(COL_REGISTRADA), "REGISTRADA " + mes(registrada));
      titulo(hoja.getRow(0).getCell(COL_ACTUALIZADA), "ACTUALIZADA A " + mes(actualizada));
      titulo(
          hoja.getRow(1).getCell(COL_FECHA_ACTUALIZADA),
          "FECHA DE LA ÚLTIMA ACTUACIÓN ADMINISTRATIVA (MES DE "
              + actualizada.getMonth().getDisplayName(TextStyle.FULL, ES).toUpperCase(ES)
              + ")");

      Row modelo = hoja.getRow(PRIMERA_FILA);
      CellStyle[] estilos = new CellStyle[COLUMNAS];
      for (int c = 0; c < COLUMNAS; c++) {
        Cell celda = modelo == null ? null : modelo.getCell(c);
        estilos[c] = celda == null ? null : celda.getCellStyle();
      }
      for (int i = 0; i < filas.size(); i++) {
        int r = PRIMERA_FILA + i;
        Row row = hoja.getRow(r) != null ? hoja.getRow(r) : hoja.createRow(r);
        if (modelo != null) {
          row.setHeight(modelo.getHeight());
        }
        Object[] valores = valores(filas.get(i));
        for (int c = 0; c < COLUMNAS; c++) {
          Cell cell = row.getCell(c) != null ? row.getCell(c) : row.createCell(c);
          if (estilos[c] != null) {
            cell.setCellStyle(estilos[c]);
          }
          escribir(cell, valores[c]);
        }
      }
      int ultima = PRIMERA_FILA + Math.max(filas.size(), 1) - 1;
      hoja.setAutoFilter(new CellRangeAddress(1, ultima, 0, COLUMNAS - 1));
      hoja.createFreezePane(0, PRIMERA_FILA);
      wb.write(out);
      return out.toByteArray();
    }
  }

  static Object[] valores(Fila f) {
    // Zonal, sucursal, fecha de plazo vencido, fecha del auto de pago y riesgo actual aún no
    // existen en Lexia: quedan vacías.
    return new Object[] {
      f.nro(), f.operacion(), null, null, f.oficina(), f.uec(), f.coactivado(), null, null, f.juicio(),
      f.cuantiaInicial(), null,
      f.etapaRegistrada(), f.fechaRegistrada(), f.observacionRegistrada(),
      f.etapaActualizada(), f.fechaActualizada(), f.observacionActualizada(),
      f.sae()
    };
  }

  /** {@code FEBRERO 2026}. */
  static String mes(YearMonth mes) {
    return mes.getMonth().getDisplayName(TextStyle.FULL, ES).toUpperCase(ES) + " " + mes.getYear();
  }

  /**
   * La plantilla guarda sus textos como inlineStr: POI escribiría el valor nuevo en {@code <v>} y
   * dejaría el viejo en {@code <is>}, que es el que leen Excel y la vista previa. Vaciar primero lo
   * quita.
   */
  private static void titulo(Cell cell, String texto) {
    cell.setBlank();
    cell.setCellValue(texto);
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
