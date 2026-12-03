package com.lexia.api.modules.expedientes.escrituracion.masivo;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class ResumenLoteXlsxTest {

  @Test
  void escribeCabeceraYFilasLegiblesDesdeElExcel() throws IOException {
    byte[] xlsx =
        ResumenLoteXlsx.escribir(
            List.of("Código", "PDF ok", "Confianza"),
            List.of(List.of("LEX-2026-001", 3L, 87)));

    try (XSSFWorkbook libro = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
      var hoja = libro.getSheetAt(0);
      assertEquals("Código", hoja.getRow(0).getCell(0).getStringCellValue());
      assertEquals("LEX-2026-001", hoja.getRow(1).getCell(0).getStringCellValue());
      assertEquals(3d, hoja.getRow(1).getCell(1).getNumericCellValue());
      assertEquals(87d, hoja.getRow(1).getCell(2).getNumericCellValue());
    }
  }

  @Test
  void textoConAspectoDeFormulaQuedaComoTexto() throws IOException {
    byte[] xlsx =
        ResumenLoteXlsx.escribir(
            List.of("Hallazgos"), List.of(List.of("=HYPERLINK(\"http://x\",\"a\")")));

    try (XSSFWorkbook libro = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
      Cell celda = libro.getSheetAt(0).getRow(1).getCell(0);
      assertEquals(CellType.STRING, celda.getCellType());
      assertEquals("=HYPERLINK(\"http://x\",\"a\")", celda.getStringCellValue());
    }
  }
}
