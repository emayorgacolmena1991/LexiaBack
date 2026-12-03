package com.lexia.api.modules.expedientes.escrituracion.masivo;

import com.lexia.api.common.api.ApiException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.http.HttpStatus;

/**
 * Excel del resumen de un lote. Los textos van como celdas de texto (no fórmulas): un nombre o un
 * hallazgo que empiece por «=» no se ejecuta al abrir el archivo.
 */
final class ResumenLoteXlsx {

  private static final int ANCHO_COLUMNA = 22 * 256;

  private ResumenLoteXlsx() {}

  static byte[] escribir(List<String> cabecera, List<List<Object>> filas) {
    try (XSSFWorkbook libro = new XSSFWorkbook();
        ByteArrayOutputStream salida = new ByteArrayOutputStream()) {
      var hoja = libro.createSheet("Resumen");
      var encabezado = hoja.createRow(0);
      for (int c = 0; c < cabecera.size(); c++) {
        encabezado.createCell(c).setCellValue(cabecera.get(c));
        hoja.setColumnWidth(c, ANCHO_COLUMNA);
      }
      for (int r = 0; r < filas.size(); r++) {
        var fila = hoja.createRow(r + 1);
        List<Object> valores = filas.get(r);
        for (int c = 0; c < valores.size(); c++) {
          Object valor = valores.get(c);
          var celda = fila.createCell(c);
          if (valor instanceof Number numero) {
            celda.setCellValue(numero.doubleValue());
          } else {
            celda.setCellValue(valor == null ? "" : String.valueOf(valor));
          }
        }
      }
      libro.write(salida);
      return salida.toByteArray();
    } catch (IOException ex) {
      throw new ApiException(
          HttpStatus.INTERNAL_SERVER_ERROR, "EXPORTAR_LOTE", "No se pudo generar el Excel del lote.");
    }
  }
}
