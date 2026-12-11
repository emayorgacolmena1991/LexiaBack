package com.lexia.api.modules.expedientes.coactivas.reportes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaInformeColumnas.Columna;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizExcel.Fila;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class CoactivaInformeColumnasTest {

  private static Fila fila() {
    return new Fila(
        "0760000101", "ZONAL 4", "Manta", "MANTA 1", "MOREIRA PARRAGA LUIS", "DELEGADO", "ESTUDIO",
        "076-2024-00001", "MEDIDAS CAUTELARES", LocalDate.of(2026, 11, 20), null, null, false, "Obs.",
        "NOTIFICACIÓN (COA)", LocalDate.of(2026, 11, 3), LocalDate.of(2026, 1, 5), null, null, null,
        Set.of(CoactivaMatrizExcel.COL_AUTO_PAGO));
  }

  @Test
  void catalogoSaleDeLaPlantilla() {
    List<Columna> cols = CoactivaInformeColumnas.catalogo();
    assertEquals(45, cols.size());
    assertEquals("A", cols.get(0).clave());
    assertEquals("OPERACIÓN", cols.get(0).nombre());
    assertEquals("DETALLE", cols.get(0).bloque());
    assertEquals("NRO. DE JUICIO", cols.get(9).nombre());
    assertEquals("OBSERVACIONES", cols.get(42).nombre()); // AQ no tiene nombre en la fila 3
    assertTrue(cols.get(42).banco());
    assertEquals("AR", cols.get(43).clave());
    assertFalse(cols.get(43).banco());
  }

  @Test
  void elegirValidaYConservaElOrden() {
    assertEquals(
        List.of("J", "A", "AR"),
        CoactivaInformeColumnas.elegir(List.of("j", "A", "A", "AR")).stream().map(Columna::clave).toList());
    assertThrows(ApiException.class, () -> CoactivaInformeColumnas.elegir(List.of("ZZ")));
    assertThrows(ApiException.class, () -> CoactivaInformeColumnas.elegir(List.of(" ")));
  }

  @Test
  void excelConColumnasElegidas() throws Exception {
    byte[] bytes =
        CoactivaInformeColumnas.generar(List.of(fila()), CoactivaInformeColumnas.elegir(List.of("J", "E", "K", "M", "AR")));
    try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
      XSSFSheet hoja = wb.getSheet(CoactivaMatrizExcel.HOJA);
      assertEquals(1, wb.getNumberOfSheets());
      assertEquals("NRO. DE JUICIO", hoja.getRow(0).getCell(0).getStringCellValue());
      assertEquals("ETAPA PROCESAL ANTERIOR", hoja.getRow(0).getCell(4).getStringCellValue());
      assertEquals("076-2024-00001", hoja.getRow(1).getCell(0).getStringCellValue());
      assertEquals("MOREIRA PARRAGA LUIS", hoja.getRow(1).getCell(1).getStringCellValue());
      assertEquals("MEDIDAS CAUTELARES", hoja.getRow(1).getCell(2).getStringCellValue());
      Cell autoPago = hoja.getRow(1).getCell(3);
      assertEquals(LocalDate.of(2026, 1, 5), autoPago.getLocalDateTimeCellValue().toLocalDate());
      assertEquals(FillPatternType.SOLID_FOREGROUND, autoPago.getCellStyle().getFillPattern()); // de la IA
      assertEquals("NOTIFICACIÓN (COA)", hoja.getRow(1).getCell(4).getStringCellValue());
    }
  }

  @Test
  void oficialSinIntervinientesNiControlLexia() throws Exception {
    try (InputStream plantilla = new ClassPathResource(CoactivaMatrizExcel.PLANTILLA).getInputStream();
        XSSFWorkbook wb =
            new XSSFWorkbook(new ByteArrayInputStream(CoactivaMatrizExcel.generarOficial(plantilla, List.of(fila()))))) {
      assertEquals(1, wb.getNumberOfSheets());
      XSSFSheet hoja = wb.getSheet(CoactivaMatrizExcel.HOJA);
      assertNull(hoja.getRow(2).getCell(CoactivaMatrizExcel.COL_ETAPA_ANTERIOR));
      assertNull(hoja.getRow(1).getCell(CoactivaMatrizExcel.COL_ETAPA_ANTERIOR));
      assertNull(hoja.getRow(CoactivaMatrizExcel.PRIMERA_FILA).getCell(CoactivaMatrizExcel.COL_ETAPA_ANTERIOR));
      assertEquals(
          "076-2024-00001",
          hoja.getRow(CoactivaMatrizExcel.PRIMERA_FILA).getCell(CoactivaMatrizExcel.COL_JUICIO).getStringCellValue());
      assertTrue(hoja.getMergedRegions().stream().allMatch(m -> m.getLastColumn() < CoactivaMatrizExcel.COLUMNAS_BANCO));
    }
  }
}
