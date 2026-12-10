package com.lexia.api.modules.expedientes.coactivas.reportes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
import java.util.Map;
import java.util.Set;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class CoactivaMatrizExcelTest {

  private static Fila fila(String juicio, String etapa, boolean convenio) {
    return new Fila(
        "0680241189", null, "MANTA (AG.)", "MANTA 1", "PEREZ JUAN", "ABG. DELEGADA", "ESTUDIO PRUEBA",
        juicio, etapa, LocalDate.of(2026, 5, 10), null, LocalDate.of(2026, 1, 13), convenio,
        "Observación", "NOTIFICACIÓN (COA)", LocalDate.of(2026, 4, 2), null, null, null, null, Set.of());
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
      // Ninguna fila de datos oculta ni a altura 0, y el autofiltro cubre A3:AQ<última> sin criterios.
      for (Row datos : List.of(r, r2)) {
        assertFalse(datos.getZeroHeight(), "fila " + (datos.getRowNum() + 1) + " oculta");
        assertTrue(datos.getHeight() > 0, "fila " + (datos.getRowNum() + 1) + " con altura 0");
      }
      var filtro = hoja.getCTWorksheet().getAutoFilter();
      assertEquals("A3:AS5", filtro.getRef());
      assertEquals(0, filtro.sizeOfFilterColumnArray());
    }
    // El informe oficial del banco (A-AQ) debe cumplir lo mismo.
    try (InputStream plantilla = new ClassPathResource(CoactivaMatrizExcel.PLANTILLA).getInputStream();
        XSSFWorkbook oficial =
            new XSSFWorkbook(new ByteArrayInputStream(CoactivaMatrizExcel.generarOficial(plantilla, filas)))) {
      XSSFSheet hoja = oficial.getSheet(CoactivaMatrizExcel.HOJA);
      for (int r = CoactivaMatrizExcel.PRIMERA_FILA; r <= CoactivaMatrizExcel.PRIMERA_FILA + 1; r++) {
        assertFalse(hoja.getRow(r).getZeroHeight(), "fila " + (r + 1) + " oculta en el informe oficial");
      }
      var filtro = hoja.getCTWorksheet().getAutoFilter();
      assertEquals("A3:AQ5", filtro.getRef());
      assertEquals(0, filtro.sizeOfFilterColumnArray());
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
            "0690000001", null, "JIPIJAPA (AG.)", "MANTA 1", "LOPEZ ANA", null, "ESTUDIO PRUEBA", "069-2022-00031",
            "EMBARGO", null, null, null, false, null, null, null, null, null, null, null, Set.of());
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

  @Test
  void celdasDeIaSalenEnAmarilloConComentario() throws Exception {
    Fila conIa =
        new Fila(
            "0680241189", "ZONAL 4", "MANTA (AG.)", "MANTA 1", "PEREZ JUAN", null, "ESTUDIO PRUEBA",
            "068-2020-00178", "MEDIDAS CAUTELARES", null, null, null, true, null, null, null,
            LocalDate.of(2023, 1, 4), "4 de enerito", "RES-2025-30", 48,
            Set.of(
                CoactivaMatrizExcel.COL_ZONAL,
                CoactivaMatrizExcel.COL_AUTO_PAGO,
                CoactivaMatrizExcel.COL_FECHA_CONVENIO,
                CoactivaMatrizExcel.COL_RESOLUCION_CONVENIO,
                CoactivaMatrizExcel.COL_CUOTAS_CONVENIO));
    try (XSSFWorkbook wb = generar(List.of(conIa), List.of())) {
      Row r = wb.getSheet(CoactivaMatrizExcel.HOJA).getRow(CoactivaMatrizExcel.PRIMERA_FILA);
      // Fecha interpretada: celda de fecha, amarilla y con comentario.
      var autoPago = r.getCell(CoactivaMatrizExcel.COL_AUTO_PAGO);
      assertEquals(LocalDate.of(2023, 1, 4), autoPago.getLocalDateTimeCellValue().toLocalDate());
      assertAmarillo(autoPago.getCellStyle());
      assertEquals(CoactivaMatrizExcel.NOTA_IA, autoPago.getCellComment().getString().getString());
      // Fecha no interpretable: queda el texto literal, también marcado.
      assertEquals("4 de enerito", r.getCell(CoactivaMatrizExcel.COL_FECHA_CONVENIO).getStringCellValue());
      assertAmarillo(r.getCell(CoactivaMatrizExcel.COL_FECHA_CONVENIO).getCellStyle());
      assertEquals(48, (int) r.getCell(CoactivaMatrizExcel.COL_CUOTAS_CONVENIO).getNumericCellValue());
      assertEquals("ZONAL 4", r.getCell(CoactivaMatrizExcel.COL_ZONAL).getStringCellValue());
      assertNotNull(r.getCell(CoactivaMatrizExcel.COL_ZONAL).getCellComment());
      // Dato de BD: sin marca.
      assertEquals(null, r.getCell(CoactivaMatrizExcel.COL_OPERACION).getCellComment());
      assertEquals("SI", r.getCell(CoactivaMatrizExcel.COL_CONVENIO).getStringCellValue());
      assertEquals(null, r.getCell(CoactivaMatrizExcel.COL_CONVENIO).getCellComment());
    }
  }

  @Test
  void sinDatoDeIaLasColumnasDelBancoSiguenEnNo() throws Exception {
    try (XSSFWorkbook wb = generar(List.of(fila("068-2020-00178", "EMBARGO", false)), List.of())) {
      Row r = wb.getSheet(CoactivaMatrizExcel.HOJA).getRow(CoactivaMatrizExcel.PRIMERA_FILA);
      assertEquals("NO", r.getCell(CoactivaMatrizExcel.COL_AUTO_PAGO).getStringCellValue());
      assertEquals("NO", r.getCell(CoactivaMatrizExcel.COL_CUOTAS_CONVENIO).getStringCellValue());
      assertEquals(null, r.getCell(CoactivaMatrizExcel.COL_AUTO_PAGO).getCellComment());
      assertEquals(CellType.BLANK, r.getCell(CoactivaMatrizExcel.COL_ZONAL).getCellType());
    }
  }

  @Test
  void valoresDeIaNormalizados() {
    Map<String, Object> ia =
        Map.of(
            "numero_zona", "Zonal 4",
            "fecha_orden_pago_inmediato", "4 de enero de 2023",
            "fecha_convenio", "[DATO EN TEXTO NO EXTRAÍDO POR IA]",
            "numero_resolucion_facilidad", " No.54 ",
            "numero_cuotas", 48);
    assertEquals("ZONAL 4", CoactivaMatrizService.zonalIa(ia));
    assertEquals(LocalDate.of(2023, 1, 4), CoactivaMatrizService.fechaIa(ia, "fecha_orden_pago_inmediato"));
    assertEquals(null, CoactivaMatrizService.fechaIa(ia, "fecha_convenio"));
    assertEquals("No.54", CoactivaMatrizService.textoIa(ia, "numero_resolucion_facilidad"));
    assertEquals(48, CoactivaMatrizService.cuotasIa(ia));
    assertEquals(36, CoactivaMatrizService.cuotasIa(Map.of("numero_cuotas", "36")));
    assertEquals("treinta y seis", CoactivaMatrizService.cuotasIa(Map.of("numero_cuotas", "treinta y seis")));
    assertEquals("ZONAL 2", CoactivaMatrizService.zonalIa(Map.of("numero_zona", 2)));
  }

  @Test
  void vistaMarcaElOrigenDeCadaCelda() {
    Fila f =
        new Fila(
            "0680241189", "ZONAL 4", "MANTA (AG.)", null, "PEREZ JUAN", null, "ESTUDIO PRUEBA", "068-2020-00178",
            "EMBARGO", null, null, null, false, null, null, null, LocalDate.of(2023, 1, 4), null, null, null,
            Set.of(CoactivaMatrizExcel.COL_ZONAL, CoactivaMatrizExcel.COL_AUTO_PAGO));
    var vista = CoactivaMatrizService.vistaFila(f);
    assertEquals("IA", vista.origen().get("zonal"));
    assertEquals("IA", vista.origen().get("autoPago"));
    assertEquals("BD", vista.origen().get("operacion"));
    assertEquals("BD", vista.origen().get("sae"));
    assertEquals(false, vista.origen().containsKey("uec"));
  }

  private static void assertAmarillo(CellStyle estilo) {
    assertEquals(FillPatternType.SOLID_FOREGROUND, estilo.getFillPattern());
    assertEquals("FFFFFF00", ((XSSFCellStyle) estilo).getFillForegroundXSSFColor().getARGBHex());
  }
}
