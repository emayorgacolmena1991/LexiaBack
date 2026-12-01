package com.lexia.api.modules.expedientes.cierre;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.List;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class InformeLegalExcelTest {

  private static final List<String> CELDAS =
      List.of("C4", "C5", "C9", "C14", "C16", "C17", "C18", "E21", "F24", "F25", "F26", "E30", "E32", "E34", "C39", "C45", "C53");

  private static InformeLegal.Datos datos(String notaria) {
    return new InformeLegal.Datos(
        "NIP-123", "DARIO SINTETICO", "COMPRAVENTA E HIPOTECA – VIVIENDA", "Solar 1 manzana 2", "TARQUI",
        "GUAYAQUIL", "GUAYAS", "85.000,00", notaria, "1 de octubre de 2026", "10 de octubre de 2026",
        "ANA PRUEBA", "Comparece mediante apoderado: ANA PRUEBA.", "Guayaquil", "27 de noviembre de 2026",
        "Abogada Prueba", "999", true, List.of());
  }

  private static String valor(XSSFSheet sheet, String ref) {
    var c = new CellReference(ref);
    return sheet.getRow(c.getRow()).getCell(c.getCol()).getStringCellValue();
  }

  private static short estilo(XSSFSheet sheet, String ref) {
    var c = new CellReference(ref);
    var row = sheet.getRow(c.getRow());
    var cell = row == null ? null : row.getCell(c.getCol());
    return cell == null ? -1 : cell.getCellStyle().getIndex();
  }

  @Test
  void llenaLasCeldasSinTocarElFormato() throws Exception {
    byte[] xlsx = InformeLegal.escribir(datos("Notaría Sintética"));
    try (InputStream in = new ClassPathResource(InformeLegal.RECURSO).getInputStream();
        var plantilla = new XSSFWorkbook(in);
        var generado = new XSSFWorkbook(new ByteArrayInputStream(xlsx))) {
      XSSFSheet p = plantilla.getSheetAt(0);
      XSSFSheet g = generado.getSheetAt(0);
      assertEquals("NIP: NIP-123", valor(g, "C4"));
      assertEquals("Nombres y Apellidos Propietario del Bien: DARIO SINTETICO", valor(g, "C5"));
      assertEquals("Parroquia: TARQUI", valor(g, "C16"));
      assertEquals("85.000,00", valor(g, "E21"));
      assertEquals("Notaría Sintética", valor(g, "F24"));
      assertEquals("DARIO SINTETICO", valor(g, "E30"));
      assertEquals("ANA PRUEBA", valor(g, "E32"));
      assertEquals("BIESS", valor(g, "E34"));
      assertEquals("Comparece mediante apoderado: ANA PRUEBA.", valor(g, "C39"));
      assertEquals("Guayaquil, 27 de noviembre de 2026", valor(g, "C45"));
      assertEquals("Elaborado por: Ab. Abogada Prueba\nReg.Prof. 999", valor(g, "C53"));
      for (String ref : CELDAS) {
        if (estilo(p, ref) >= 0) {
          assertEquals(estilo(p, ref), estilo(g, ref), "estilo de " + ref);
        }
      }
      assertEquals(p.getNumMergedRegions(), g.getNumMergedRegions());
      assertEquals(plantilla.getAllPictures().size(), generado.getAllPictures().size());
    }
  }

  @Test
  void sinDatosDeCierreListaFaltantes() {
    List<InformeLegal.Faltante> faltantes = InformeLegal.faltantes(datos(""));
    assertEquals(
        List.of(new InformeLegal.Faltante("NOTARIA", "Notaría de la escritura nueva")), faltantes);
    assertTrue(InformeLegal.faltantes(datos("N")).isEmpty());
  }

  @Test
  void faltantesDeLosCamposEditablesSeIdentificanPorCodigo() {
    var sinUbicacion =
        new InformeLegal.Datos(
            "NIP-123", "DARIO SINTETICO", "COMPRAVENTA", "", "", "", "", "", "N",
            "f", "f", "ANA PRUEBA", "", "Guayaquil", "f", "Abogada", "999", true, List.of());
    List<String> codigos = InformeLegal.faltantes(sinUbicacion).stream().map(InformeLegal.Faltante::codigo).toList();
    assertEquals(
        List.of("DESCRIPCION_INMUEBLE", "PARROQUIA", "CANTON", "PROVINCIA", "CUANTIA"), codigos);
  }
}
