package com.lexia.api.modules.expedientes.coactivas.reportes;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizExcel.Fila;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.Font;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.core.io.ClassPathResource;

/**
 * Columnas de BASE GENERAL tal como están en la plantilla (letra, nombre de la fila 3 y bloque de las
 * filas 1-2) y un Excel simple con solo las columnas elegidas, en el orden pedido.
 */
final class CoactivaInformeColumnas {

  /** Una columna de BASE GENERAL. {@code banco} = false para AR/AS (control de Lexia). */
  record Columna(String clave, int indice, String nombre, String bloque, boolean banco) {}

  private static volatile List<Columna> catalogo;

  private CoactivaInformeColumnas() {}

  static List<Columna> catalogo() {
    List<Columna> lista = catalogo;
    if (lista == null) {
      try (InputStream in = new ClassPathResource(CoactivaMatrizExcel.PLANTILLA).getInputStream();
          XSSFWorkbook wb = new XSSFWorkbook(in)) {
        lista = leer(wb.getSheet(CoactivaMatrizExcel.HOJA));
        catalogo = lista;
      } catch (IOException e) {
        throw new UncheckedIOException("No se pudo leer la plantilla del informe", e);
      }
    }
    return lista;
  }

  private static List<Columna> leer(XSSFSheet hoja) {
    List<Columna> lista = new ArrayList<>();
    for (int c = 0; c < CoactivaMatrizExcel.COLUMNAS; c++) {
      String bloque = texto(hoja, 1, c);
      if (bloque.isEmpty()) {
        bloque = texto(hoja, 0, c);
      }
      String nombre = texto(hoja, 2, c);
      if (nombre.isEmpty()) {
        nombre = bloque; // AQ no tiene nombre en la fila 3: es el bloque OBSERVACIONES.
      }
      lista.add(
          new Columna(
              CellReference.convertNumToColString(c), c, nombre, bloque, c < CoactivaMatrizExcel.COLUMNAS_BANCO));
    }
    return List.copyOf(lista);
  }

  /** Texto de la celda o, si está dentro de una combinación, el de su esquina superior izquierda. */
  private static String texto(XSSFSheet hoja, int r, int c) {
    for (CellRangeAddress m : hoja.getMergedRegions()) {
      if (m.isInRange(r, c)) {
        r = m.getFirstRow();
        c = m.getFirstColumn();
        break;
      }
    }
    Row row = hoja.getRow(r);
    Cell cell = row == null ? null : row.getCell(c);
    return cell == null ? "" : cell.toString().replaceAll("\\s+", " ").trim();
  }

  /** Valida las claves pedidas (A, B, …, AS), sin repetir y en el orden pedido. */
  static List<Columna> elegir(Collection<String> claves) {
    Map<String, Columna> porClave =
        catalogo().stream().collect(Collectors.toMap(Columna::clave, Function.identity()));
    LinkedHashSet<Columna> elegidas = new LinkedHashSet<>();
    for (String clave : claves) {
      String limpia = clave == null ? "" : clave.trim().toUpperCase(Locale.ROOT);
      if (limpia.isEmpty()) {
        continue;
      }
      Columna col = porClave.get(limpia);
      if (col == null) {
        throw ApiException.badRequest("La columna " + limpia + " no existe en el informe.");
      }
      elegidas.add(col);
    }
    if (elegidas.isEmpty()) {
      throw ApiException.badRequest("Elige al menos una columna.");
    }
    return List.copyOf(elegidas);
  }

  /** Excel de una hoja con cabecera de una fila y solo las columnas elegidas. */
  static byte[] generar(List<Fila> filas, List<Columna> columnas) {
    try (XSSFWorkbook wb = new XSSFWorkbook();
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      XSSFSheet hoja = wb.createSheet(CoactivaMatrizExcel.HOJA);
      XSSFCellStyle cabecera = wb.createCellStyle();
      Font negrita = wb.createFont();
      negrita.setBold(true);
      cabecera.setFont(negrita);
      cabecera.setWrapText(true);
      cabecera.setFillForegroundColor(new XSSFColor(new byte[] {(byte) 0xDB, (byte) 0xE4, (byte) 0xF0}, null));
      cabecera.setFillPattern(FillPatternType.SOLID_FOREGROUND);
      CellStyle fecha = wb.createCellStyle();
      fecha.setDataFormat(wb.createDataFormat().getFormat("dd/mm/yyyy"));
      XSSFCellStyle ia = wb.createCellStyle();
      ia.setFillForegroundColor(new XSSFColor(new byte[] {(byte) 0xFF, (byte) 0xFF, 0x00}, null));
      ia.setFillPattern(FillPatternType.SOLID_FOREGROUND);
      XSSFCellStyle iaFecha = wb.createCellStyle();
      iaFecha.cloneStyleFrom(ia);
      iaFecha.setDataFormat(fecha.getDataFormat());

      Row titulos = hoja.createRow(0);
      for (int c = 0; c < columnas.size(); c++) {
        Cell cell = titulos.createCell(c);
        cell.setCellValue(columnas.get(c).nombre());
        cell.setCellStyle(cabecera);
        hoja.setColumnWidth(c, 22 * 256);
      }
      for (int i = 0; i < filas.size(); i++) {
        Fila fila = filas.get(i);
        Object[] valores = CoactivaMatrizExcel.valores(fila);
        Row row = hoja.createRow(1 + i);
        for (int c = 0; c < columnas.size(); c++) {
          int indice = columnas.get(c).indice();
          Object valor = valores[indice];
          Cell cell = row.createCell(c);
          boolean deIa =
              fila.columnasIa().contains(indice) && valor != null && !CoactivaMatrizExcel.NO.equals(valor);
          if (valor instanceof LocalDate f) {
            cell.setCellValue(f);
            cell.setCellStyle(deIa ? iaFecha : fecha);
          } else {
            if (valor instanceof Integer n) {
              cell.setCellValue(n);
            } else if (valor != null) {
              cell.setCellValue(valor.toString());
            }
            if (deIa) {
              cell.setCellStyle(ia);
            }
          }
        }
      }
      hoja.setAutoFilter(new CellRangeAddress(0, Math.max(filas.size(), 1), 0, columnas.size() - 1));
      hoja.createFreezePane(0, 1);
      wb.write(out);
      return out.toByteArray();
    } catch (IOException e) {
      throw new UncheckedIOException("No se pudo generar el informe", e);
    }
  }
}
