package com.lexia.api.modules.expedientes.coactivas.reportes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.expedientes.coactivas.CoactivaEtapa;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizExcel.Fila;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizExcel.Interviniente;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class CoactivaMatrizExcelTest {

  private static Fila fila(String juicio, String etapa, boolean convenio) {
    return new Fila(
        "0680241189", "MANTA (AG.)", "MANTA 1", "PEREZ JUAN", "ABG. DELEGADA", "ESTUDIO PRUEBA",
        juicio, etapa, LocalDate.of(2026, 5, 10), null, LocalDate.of(2026, 1, 13), convenio,
        "Observación", "NOTIFICACIÓN (COA)", LocalDate.of(2026, 4, 2));
  }

  private static XSSFWorkbook generar(List<Fila> filas, List<Interviniente> personas) throws Exception {
    try (InputStream plantilla = new ClassPathResource(CoactivaMatrizExcel.PLANTILLA).getInputStream()) {
      return new XSSFWorkbook(new ByteArrayInputStream(CoactivaMatrizExcel.generar(plantilla, filas, personas)));
    }
  }

  @Test
  void plantillaTraeCabeceraDelBancoYColumnasDeControl() throws Exception {
    try (XSSFWorkbook wb = generar(List.of(), List.of())) {
      XSSFSheet hoja = wb.getSheet(CoactivaMatrizExcel.HOJA);
      Row cabecera = hoja.getRow(2);
      assertEquals("OPERACIÓN", cabecera.getCell(CoactivaMatrizExcel.COL_OPERACION).getStringCellValue());
      assertEquals("NRO. DE JUICIO", cabecera.getCell(CoactivaMatrizExcel.COL_JUICIO).getStringCellValue());
      assertEquals("CONVENIO DE PAGO (SI/NO)", cabecera.getCell(CoactivaMatrizExcel.COL_CONVENIO).getStringCellValue());
      assertEquals(
          "ETAPA PROCESAL ANTERIOR", cabecera.getCell(CoactivaMatrizExcel.COL_ETAPA_ANTERIOR).getStringCellValue());
      assertNotNull(wb.getSheet(CoactivaMatrizExcel.HOJA_INTERVINIENTES));
    }
  }

  @Test
  void escribeFilasConNoEnLoQueFaltaYTextoConCeros() throws Exception {
    List<Fila> filas = List.of(fila("068-2020-00178", "MEDIDAS CAUTELARES", false), fila("068-2020-00179", null, true));
    try (XSSFWorkbook wb = generar(filas, List.of())) {
      XSSFSheet hoja = wb.getSheet(CoactivaMatrizExcel.HOJA);
      Row r = hoja.getRow(CoactivaMatrizExcel.PRIMERA_FILA);
      assertEquals(CellType.STRING, r.getCell(CoactivaMatrizExcel.COL_OPERACION).getCellType());
      assertEquals("0680241189", r.getCell(CoactivaMatrizExcel.COL_OPERACION).getStringCellValue());
      assertEquals("MEDIDAS CAUTELARES", r.getCell(CoactivaMatrizExcel.COL_ETAPA).getStringCellValue());
      assertEquals(
          LocalDate.of(2026, 5, 10),
          r.getCell(CoactivaMatrizExcel.COL_ULTIMA_ACTUACION).getLocalDateTimeCellValue().toLocalDate());
      // Sin citación y sin oficios: el banco pone NO.
      assertEquals("NO", r.getCell(CoactivaMatrizExcel.COL_CITACION).getStringCellValue());
      assertEquals("NO", r.getCell(16).getStringCellValue());
      assertEquals("NO", r.getCell(CoactivaMatrizExcel.COL_CONVENIO).getStringCellValue());
      // El bloque de detalle sin dato queda vacío, no "NO".
      assertEquals(CellType.BLANK, r.getCell(1).getCellType());

      Row r2 = hoja.getRow(CoactivaMatrizExcel.PRIMERA_FILA + 1);
      assertEquals("NO", r2.getCell(CoactivaMatrizExcel.COL_ETAPA).getStringCellValue());
      assertEquals("SI", r2.getCell(CoactivaMatrizExcel.COL_CONVENIO).getStringCellValue());
      assertEquals("NOTIFICACIÓN (COA)", r2.getCell(CoactivaMatrizExcel.COL_ETAPA_ANTERIOR).getStringCellValue());
      assertTrue(hoja.getRow(CoactivaMatrizExcel.PRIMERA_FILA + 2) == null);
    }
  }

  @Test
  void hojaDeIntervinientesUnaFilaPorPersona() throws Exception {
    List<Interviniente> personas =
        List.of(
            new Interviniente("068-2020-00178", "0680241189", "DEUDOR", "PEREZ JUAN", "0912345678",
                "a@b.com", null, "12/01/2024 / 15/01/2024", "BOLETA", true),
            new Interviniente("068-2020-00178", "0680241189", "GARANTE 1", "LOPEZ ANA", "0923456789",
                null, null, null, null, false));
    try (XSSFWorkbook wb = generar(List.of(), personas)) {
      XSSFSheet hoja = wb.getSheet(CoactivaMatrizExcel.HOJA_INTERVINIENTES);
      assertEquals("0912345678", hoja.getRow(1).getCell(4).getStringCellValue());
      assertEquals("SI", hoja.getRow(1).getCell(9).getStringCellValue());
      assertEquals("GARANTE 1", hoja.getRow(2).getCell(2).getStringCellValue());
      assertEquals("NO", hoja.getRow(2).getCell(9).getStringCellValue());
    }
  }

  @Test
  void etapasConNombreDelBanco() {
    assertEquals("ORDEN DE PAGO INMEDIATO (COA)", CoactivaMatrizEtapas.banco(CoactivaEtapa.OPI_EMITIDA));
    assertEquals("NOTIFICACIÓN (COA)", CoactivaMatrizEtapas.banco("NOTIFICACION_COA"));
    assertEquals("CONVENIO DE PAGO", CoactivaMatrizEtapas.banco(CoactivaEtapa.CONVENIO));
    assertEquals("EMBARGO", CoactivaMatrizEtapas.banco(CoactivaEtapa.EMBARGO));
    // Etapa interna que el banco no usa: sale con el nombre de Lexia.
    assertEquals("ATENCIÓN A ESCRITO / LEVANTAMIENTO", CoactivaMatrizEtapas.banco(CoactivaEtapa.ESCRITO));
    assertEquals(null, CoactivaMatrizEtapas.banco((String) null));
  }

  @Test
  void nombreDeArchivoConUnaOficinaOConVarias() {
    assertEquals(
        "INFORME_MENSUAL_MANTA_AG_2026-05.xlsx",
        CoactivaMatrizService.nombreArchivo("MANTA (AG.)", YearMonth.of(2026, 5)));
    // Varias oficinas o todas: sin sufijo.
    assertEquals("INFORME_MENSUAL_2026-05.xlsx", CoactivaMatrizService.nombreArchivo(null, YearMonth.of(2026, 5)));
  }

  @Test
  void variasOficinasEnLaMismaHoja() throws Exception {
    Fila manta = fila("068-2020-00178", "MEDIDAS CAUTELARES", false);
    Fila jipijapa =
        new Fila(
            "0690000001", "JIPIJAPA (AG.)", "MANTA 1", "LOPEZ ANA", null, "ESTUDIO PRUEBA", "069-2022-00031",
            "EMBARGO", null, null, null, false, null, null, null);
    try (XSSFWorkbook wb = generar(List.of(manta, jipijapa), List.of())) {
      XSSFSheet hoja = wb.getSheet(CoactivaMatrizExcel.HOJA);
      assertEquals(
          "MANTA (AG.)",
          hoja.getRow(CoactivaMatrizExcel.PRIMERA_FILA).getCell(CoactivaMatrizExcel.COL_OFICINA).getStringCellValue());
      assertEquals(
          "JIPIJAPA (AG.)",
          hoja.getRow(CoactivaMatrizExcel.PRIMERA_FILA + 1).getCell(CoactivaMatrizExcel.COL_OFICINA).getStringCellValue());
    }
  }
}
