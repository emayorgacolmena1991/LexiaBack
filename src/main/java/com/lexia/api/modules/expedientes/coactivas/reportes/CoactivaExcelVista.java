package com.lexia.api.modules.expedientes.coactivas.reportes;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Comment;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

/**
 * Lee un informe ya generado y lo devuelve como tabla para verlo en pantalla antes de descargarlo:
 * mismas hojas, cabecera con celdas combinadas, valores con el formato de Excel y celdas de IA
 * marcadas.
 */
public final class CoactivaExcelVista {

  /** Filas de datos por hoja que se muestran; el Excel lleva todas. */
  public static final int MAX_FILAS = 200;

  public record Cabecera(String v, int colspan, int rowspan) {}

  /** {@code ia}: la celda viene de una sugerencia sin confirmar; {@code nota} es su texto. */
  public record Celda(String v, boolean ia, String nota) {}

  public record Hoja(
      String nombre, List<List<Cabecera>> cabecera, List<List<Celda>> filas, int totalFilas, boolean recortada) {}

  public record Vista(String archivo, List<Hoja> hojas) {}

  private CoactivaExcelVista() {}

  /**
   * @param filasCabecera filas de cabecera por hoja; las hojas que no estén usan {@code porDefecto}.
   */
  public static Vista leer(String archivo, byte[] xlsx, Map<String, Integer> filasCabecera, int porDefecto) {
    try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
      DataFormatter formato = new DataFormatter(java.util.Locale.forLanguageTag("es-EC"));
      List<Hoja> hojas = new ArrayList<>();
      for (int i = 0; i < wb.getNumberOfSheets(); i++) {
        XSSFSheet hoja = wb.getSheetAt(i);
        int cab = filasCabecera.getOrDefault(hoja.getSheetName(), porDefecto);
        int columnas = columnas(hoja, cab);
        hojas.add(
            new Hoja(
                hoja.getSheetName(), cabecera(hoja, cab, columnas, formato), filas(hoja, cab, columnas, formato),
                datos(hoja, cab), datos(hoja, cab) > MAX_FILAS));
      }
      return new Vista(archivo, hojas);
    } catch (IOException e) {
      throw new UncheckedIOException("No se pudo leer el informe generado", e);
    }
  }

  /** Ancho de la hoja: la última columna con texto en la cabecera. */
  private static int columnas(XSSFSheet hoja, int cab) {
    int max = 0;
    for (int r = 0; r < cab; r++) {
      Row row = hoja.getRow(r);
      if (row == null) {
        continue;
      }
      for (int c = row.getLastCellNum() - 1; c >= 0; c--) {
        Cell cell = row.getCell(c);
        if (cell != null && !cell.toString().isBlank()) {
          max = Math.max(max, c + 1);
          break;
        }
      }
    }
    for (CellRangeAddress m : hoja.getMergedRegions()) {
      if (m.getFirstRow() < cab) {
        max = Math.max(max, m.getLastColumn() + 1);
      }
    }
    return max;
  }

  private static List<List<Cabecera>> cabecera(XSSFSheet hoja, int cab, int columnas, DataFormatter formato) {
    boolean[][] cubierta = new boolean[cab][columnas];
    List<List<Cabecera>> filas = new ArrayList<>();
    for (int r = 0; r < cab; r++) {
      List<Cabecera> fila = new ArrayList<>();
      for (int c = 0; c < columnas; c++) {
        if (cubierta[r][c]) {
          continue;
        }
        int colspan = 1;
        int rowspan = 1;
        for (CellRangeAddress m : hoja.getMergedRegions()) {
          if (m.getFirstRow() == r && m.getFirstColumn() == c) {
            colspan = Math.min(m.getLastColumn(), columnas - 1) - c + 1;
            rowspan = Math.min(m.getLastRow(), cab - 1) - r + 1;
            break;
          }
        }
        for (int rr = r; rr < r + rowspan; rr++) {
          for (int cc = c; cc < c + colspan; cc++) {
            cubierta[rr][cc] = true;
          }
        }
        fila.add(new Cabecera(texto(hoja.getRow(r), c, formato), colspan, rowspan));
      }
      filas.add(fila);
    }
    return filas;
  }

  private static List<List<Celda>> filas(XSSFSheet hoja, int cab, int columnas, DataFormatter formato) {
    List<List<Celda>> filas = new ArrayList<>();
    for (int r = cab; r <= hoja.getLastRowNum() && filas.size() < MAX_FILAS; r++) {
      Row row = hoja.getRow(r);
      if (vacia(row, columnas, formato)) {
        continue;
      }
      List<Celda> fila = new ArrayList<>(columnas);
      for (int c = 0; c < columnas; c++) {
        Cell cell = row.getCell(c);
        Comment comentario = cell == null ? null : cell.getCellComment();
        String nota = comentario == null ? null : comentario.getString().getString();
        boolean ia =
            CoactivaMatrizExcel.NOTA_IA.equals(nota) || CoactivaMatrizExcel.NOTA_SUGERIDO.equals(nota);
        fila.add(new Celda(texto(row, c, formato), ia, ia ? nota : null));
      }
      filas.add(fila);
    }
    return filas;
  }

  private static int datos(XSSFSheet hoja, int cab) {
    int n = 0;
    for (int r = cab; r <= hoja.getLastRowNum(); r++) {
      Row row = hoja.getRow(r);
      if (row != null && row.getPhysicalNumberOfCells() > 0) {
        for (Cell cell : row) {
          if (cell != null && !cell.toString().isBlank()) {
            n++;
            break;
          }
        }
      }
    }
    return n;
  }

  private static boolean vacia(Row row, int columnas, DataFormatter formato) {
    if (row == null) {
      return true;
    }
    for (int c = 0; c < columnas; c++) {
      if (!texto(row, c, formato).isEmpty()) {
        return false;
      }
    }
    return true;
  }

  private static String texto(Row row, int c, DataFormatter formato) {
    if (row == null) {
      return "";
    }
    Cell cell = row.getCell(c);
    return cell == null ? "" : formato.formatCellValue(cell).trim();
  }
}
