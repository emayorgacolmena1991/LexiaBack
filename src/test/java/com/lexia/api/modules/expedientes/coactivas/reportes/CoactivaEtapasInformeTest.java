package com.lexia.api.modules.expedientes.coactivas.reportes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaEtapaHistorial;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaEtapasExcel.Fila;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizService.Momento;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;

class CoactivaEtapasInformeTest {

  private static final ZoneId GYE = ZoneId.of("America/Guayaquil");
  private static final UUID TENANT = UUID.randomUUID();

  private static CoactivaExpediente expediente(LocalDate creado) {
    CoactivaExpediente e = CoactivaExpediente.create(TENANT, UUID.randomUUID(), "068-2020-00178", null);
    ReflectionTestUtils.setField(e, "createdAt", creado.atStartOfDay(GYE).toInstant());
    return e;
  }

  private static CoactivaEtapaHistorial cambio(CoactivaExpediente e, String antes, String despues, LocalDate dia) {
    CoactivaEtapaHistorial h = CoactivaEtapaHistorial.create(TENANT, e.getId(), antes, despues, "motivo " + despues, null);
    ReflectionTestUtils.setField(h, "createdAt", dia.atTime(10, 0).atZone(GYE).toInstant());
    return h;
  }

  @Test
  void etapaAlCierreDeCadaMesSaleDelHistorial() {
    CoactivaExpediente e = expediente(LocalDate.of(2025, 12, 1));
    e.confirmarEtapa("MEDIDAS_CAUTELARES", null);
    List<CoactivaEtapaHistorial> hist =
        List.of(
            cambio(e, "OPI_EMITIDA", "NOTIFICACION_COA", LocalDate.of(2026, 1, 20)),
            cambio(e, "NOTIFICACION_COA", "MEDIDAS_CAUTELARES", LocalDate.of(2026, 4, 5)));

    // Antes del primer cambio: la etapa de la que partió.
    Momento diciembre = CoactivaMatrizService.etapaAl(e, hist, LocalDate.of(2025, 12, 31), GYE);
    assertEquals("ORDEN DE PAGO INMEDIATO (COA)", diciembre.etapa());

    Momento febrero = CoactivaMatrizService.etapaAl(e, hist, YearMonth.of(2026, 2).atEndOfMonth(), GYE);
    assertEquals("NOTIFICACIÓN (COA)", febrero.etapa());
    assertEquals(LocalDate.of(2026, 1, 20), febrero.fecha());
    assertEquals("motivo NOTIFICACION_COA", febrero.observacion());

    Momento mayo = CoactivaMatrizService.etapaAl(e, hist, YearMonth.of(2026, 5).atEndOfMonth(), GYE);
    assertEquals("MEDIDAS CAUTELARES", mayo.etapa());
    assertEquals(LocalDate.of(2026, 4, 5), mayo.fecha());
  }

  @Test
  void sinHistorialUsaLaEtapaActualYSinExistirQuedaVacia() {
    CoactivaExpediente e = expediente(LocalDate.of(2026, 3, 10));
    e.confirmarEtapa("EMBARGO", null);

    assertEquals("EMBARGO", CoactivaMatrizService.etapaAl(e, List.of(), LocalDate.of(2026, 5, 31), GYE).etapa());
    // En febrero el expediente aún no existía.
    Momento febrero = CoactivaMatrizService.etapaAl(e, List.of(), LocalDate.of(2026, 2, 28), GYE);
    assertNull(febrero.etapa());
    assertNull(febrero.fecha());
  }

  @Test
  void excelNombraLosMesesYEscribeDesdeLaFila3() throws Exception {
    Fila fila =
        new Fila(1, "0680241189", "PORTOVIEJO", "PORTOVIEJO 1", "PEREZ JUAN", "068-2020-00178",
            new BigDecimal("7000.00"), "NOTIFICACIÓN (COA)", LocalDate.of(2026, 1, 20), null,
            "MEDIDAS CAUTELARES", LocalDate.of(2026, 4, 5), "Ratificación", "ESTUDIO PRUEBA");
    byte[] bytes;
    try (InputStream plantilla = new ClassPathResource(CoactivaEtapasExcel.PLANTILLA).getInputStream()) {
      bytes = CoactivaEtapasExcel.generar(plantilla, YearMonth.of(2026, 11), YearMonth.of(2026, 12), List.of(fila));
    }
    // La plantilla trae FEBRERO/MAYO en inlineStr: la vista (y Excel) deben leer los meses elegidos.
    var cabecera = CoactivaExcelVista.leer("x", bytes, java.util.Map.of(), 2).hojas().get(0).cabecera();
    assertEquals(
        List.of("REGISTRADA NOVIEMBRE 2026", "ACTUALIZADA A DICIEMBRE 2026"),
        cabecera.get(0).stream().map(c -> c.v()).filter(v -> !v.isEmpty()).toList());
    assertEquals(
        "FECHA DE LA ÚLTIMA ACTUACIÓN ADMINISTRATIVA (MES DE DICIEMBRE)",
        cabecera.get(1).get(CoactivaEtapasExcel.COL_FECHA_ACTUALIZADA).v());
    try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
      XSSFSheet hoja = wb.getSheet(CoactivaEtapasExcel.HOJA);
      assertEquals("REGISTRADA NOVIEMBRE 2026", hoja.getRow(0).getCell(CoactivaEtapasExcel.COL_REGISTRADA).getStringCellValue());
      assertEquals("ACTUALIZADA A DICIEMBRE 2026", hoja.getRow(0).getCell(CoactivaEtapasExcel.COL_ACTUALIZADA).getStringCellValue());
      Row r = hoja.getRow(CoactivaEtapasExcel.PRIMERA_FILA);
      assertEquals(1, (int) r.getCell(0).getNumericCellValue());
      assertEquals(CellType.STRING, r.getCell(1).getCellType());
      assertEquals("0680241189", r.getCell(1).getStringCellValue());
      assertEquals(CellType.BLANK, r.getCell(2).getCellType()); // zonal aún no existe
      assertEquals(7000.0, r.getCell(10).getNumericCellValue());
      assertEquals("NOTIFICACIÓN (COA)", r.getCell(CoactivaEtapasExcel.COL_REGISTRADA).getStringCellValue());
      assertEquals("MEDIDAS CAUTELARES", r.getCell(CoactivaEtapasExcel.COL_ACTUALIZADA).getStringCellValue());
      assertEquals(
          LocalDate.of(2026, 4, 5),
          r.getCell(CoactivaEtapasExcel.COL_FECHA_ACTUALIZADA).getLocalDateTimeCellValue().toLocalDate());
    }
  }

  @Test
  void nombreDelArchivoDeEtapas() {
    assertEquals(
        "ETAPAS_PROCESALES_MANTA_AG_2026-05.xlsx",
        CoactivaMatrizService.nombreArchivo("ETAPAS_PROCESALES", "MANTA (AG.)", YearMonth.of(2026, 5)));
  }

  @Test
  void soloCuentaLaEtapaConfirmadaPorLaAbogada() {
    CoactivaExpediente e = expediente(LocalDate.of(2026, 1, 5));
    // El banco reportó una etapa en el acta, pero nadie la confirmó: no sale.
    e.setEtapaReportada("MEDIDAS_CAUTELARES", "MEDIDAS CAUTELARES");
    assertNull(CoactivaMatrizService.etapa(e));
    assertNull(CoactivaMatrizService.etapaAl(e, List.of(), LocalDate.of(2026, 5, 31), GYE).etapa());

    e.confirmarEtapa("EMBARGO", null);
    assertEquals("EMBARGO", CoactivaMatrizService.etapa(e));

    // Primera confirmación posterior al mes y sin etapa confirmada antes: ese mes no tenía etapa.
    List<CoactivaEtapaHistorial> hist = List.of(cambio(e, null, "EMBARGO", LocalDate.of(2026, 4, 10)));
    assertNull(CoactivaMatrizService.etapaAl(e, hist, LocalDate.of(2026, 2, 28), GYE).etapa());
    assertEquals("EMBARGO", CoactivaMatrizService.etapaAl(e, hist, LocalDate.of(2026, 4, 30), GYE).etapa());
  }
}
