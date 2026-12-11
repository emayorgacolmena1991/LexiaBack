package com.lexia.api.modules.expedientes.coactivas.reportes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaMedida;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaNotificacion;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipante;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaControlExcel.Fila;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaControlExcel.Hoja;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.util.ReflectionTestUtils;

class CoactivaControlInformeTest {

  private static final UUID TENANT = UUID.randomUUID();
  private static final UUID EXP = UUID.randomUUID();

  private static CoactivaParticipante persona(String rol, int orden, String nombre, String emails) {
    CoactivaParticipante p = CoactivaParticipante.create(TENANT, EXP, rol, orden, nombre, "MANUAL");
    ReflectionTestUtils.setField(p, "emails", emails);
    return p;
  }

  private static CoactivaNotificacion notif(CoactivaParticipante p, String acto, String medio, LocalDate fecha, boolean valida) {
    return CoactivaNotificacion.create(TENANT, EXP, p.getId(), acto, medio, 1, fecha, null, null, null, valida, "MANUAL", null, null);
  }

  private static Fila fila(int item, String juicio, String codeudor) {
    return new Fila(
        item, "DAULE", "0270123456", juicio, "PEREZ JUAN", "0912345678", codeudor, codeudor == null ? null : "0923456789",
        "LOPEZ ANA", "0934567890", null, null, new BigDecimal("10000"),
        "06-12-2019 / 07-12-2019", null, null, null, "04-02-2022 (PERSONA)", null, null, null,
        "MEDIDAS CAUTELARES 2024", "DEUDOR: a@b.com", "Ratificar medidas", null, "Notificar OPI", LocalDate.of(2026, 1, 20));
  }

  @Test
  void notificacionesComoLasEscribenLasAbogadas() {
    CoactivaParticipante deudor = persona(CoactivaParticipante.DEUDOR, 1, "PEREZ JUAN", null);
    CoactivaParticipante garante = persona("GARANTE", 1, "LOPEZ ANA", null);
    List<CoactivaNotificacion> lista =
        List.of(
            notif(deudor, "OPI", "BOLETA", LocalDate.of(2026, 7, 14), true),
            notif(deudor, "OPI", "BOLETA", LocalDate.of(2026, 7, 20), true),
            notif(garante, "OPI", "PERSONAL", LocalDate.of(2022, 2, 4), true),
            notif(garante, "RPV", "BOLETA", LocalDate.of(2021, 5, 1), false));

    assertEquals("14-07-2026 / 20-07-2026", CoactivaControlService.notificacion(lista, deudor, "OPI"));
    assertEquals("04-02-2022 (PERSONA)", CoactivaControlService.notificacion(lista, garante, "OPI"));
    assertEquals("01-05-2021 (NO VÁLIDA)", CoactivaControlService.notificacion(lista, garante, "RPV"));
    assertNull(CoactivaControlService.notificacion(lista, deudor, "RPV"));
    assertNull(CoactivaControlService.notificacion(lista, null, "OPI"));
  }

  @Test
  void participantesPorRolYOrdenYCorreos() {
    CoactivaParticipante deudor = persona(CoactivaParticipante.DEUDOR, 1, "PEREZ JUAN", "a@b.com");
    CoactivaParticipante g2 = persona("GARANTE", 2, "SEGUNDO", null);
    CoactivaParticipante g1 = persona("GARANTE", 1, "PRIMERO", "c@d.com,e@f.com");
    List<CoactivaParticipante> gente = List.of(g2, deudor, g1);

    assertEquals("PRIMERO", CoactivaControlService.primero(gente, "GARANTE", 0).getNombreCompleto());
    assertEquals("SEGUNDO", CoactivaControlService.primero(gente, "GARANTE", 1).getNombreCompleto());
    assertNull(CoactivaControlService.primero(gente, "CODEUDOR", 0));
    assertEquals("DEUDOR: a@b.com - GARANTE: c@d.com, e@f.com", CoactivaControlService.correos(gente));
  }

  @Test
  void medidasVigentesOLevantadas() {
    CoactivaMedida vieja = CoactivaMedida.crear(TENANT, EXP, "RETENCION", null, LocalDate.of(2024, 3, 1), null);
    CoactivaMedida nueva = CoactivaMedida.crear(TENANT, EXP, "RETENCION", null, LocalDate.of(2025, 6, 1), null);
    assertEquals("MEDIDAS CAUTELARES 2024", CoactivaControlService.medidas(List.of(nueva, vieja)));
    ReflectionTestUtils.setField(vieja, "estado", "LEVANTADA");
    ReflectionTestUtils.setField(nueva, "estado", "LEVANTADA");
    assertEquals("LEVANTAMIENTO DE MEDIDAS", CoactivaControlService.medidas(List.of(nueva, vieja)));
    assertNull(CoactivaControlService.medidas(List.of()));
  }

  @Test
  void unaHojaPorUnidadCoactivaConLaCabeceraDeDaule() throws Exception {
    List<Hoja> hojas =
        List.of(
            new Hoja("DAULE", List.of(fila(1, "021-2023-00001", null), fila(2, "021-2023-00002", "VERA DOLORES"))),
            new Hoja("GUAYAQUIL 1", List.of(fila(1, "129-2022-00001", null))));
    byte[] bytes;
    try (InputStream plantilla = new ClassPathResource(CoactivaControlExcel.PLANTILLA).getInputStream()) {
      bytes = CoactivaControlExcel.generar(plantilla, hojas);
    }
    try (XSSFWorkbook wb = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
      assertEquals(2, wb.getNumberOfSheets());
      assertEquals("DAULE - DATOS JUICIOS COA", wb.getSheetName(0));
      assertEquals("GUAYAQUIL 1 - DATOS JUICIOS COA", wb.getSheetName(1));

      XSSFSheet daule = wb.getSheetAt(0);
      assertEquals("N. JUICIO", daule.getRow(1).getCell(CoactivaControlExcel.COL_JUICIO).getStringCellValue());
      Row r1 = daule.getRow(CoactivaControlExcel.PRIMERA_FILA);
      assertEquals("021-2023-00001", r1.getCell(CoactivaControlExcel.COL_JUICIO).getStringCellValue());
      assertEquals(CellType.STRING, r1.getCell(3).getCellType());
      assertEquals("0270123456", r1.getCell(3).getStringCellValue());
      // Sin codeudor: «-» en nombre y cédula, como en la base de las abogadas.
      assertEquals("-", r1.getCell(CoactivaControlExcel.COL_CODEUDOR).getStringCellValue());
      assertEquals("-", r1.getCell(CoactivaControlExcel.COL_CODEUDOR + 1).getStringCellValue());
      assertEquals("04-02-2022 (PERSONA)", r1.getCell(CoactivaControlExcel.COL_NOT_OPI_COACTIVADO).getStringCellValue());
      assertEquals("Notificar OPI", r1.getCell(CoactivaControlExcel.COL_ACCION).getStringCellValue());
      assertEquals(
          LocalDate.of(2026, 1, 20),
          r1.getCell(CoactivaControlExcel.COL_ULTIMA_ACTUACION).getLocalDateTimeCellValue().toLocalDate());
      assertEquals("VERA DOLORES", daule.getRow(CoactivaControlExcel.PRIMERA_FILA + 1).getCell(CoactivaControlExcel.COL_CODEUDOR).getStringCellValue());
      assertEquals(1, wb.getSheetAt(1).getLastRowNum() - CoactivaControlExcel.PRIMERA_FILA + 1);
    }
  }

  @Test
  void nombresDeHojaValidosYSinRepetir() {
    Set<String> usados = new HashSet<>();
    assertEquals("GUAYAQUIL 1 - DATOS JUICIOS COA", CoactivaControlExcel.nombreHoja("Guayaquil 1", usados));
    assertEquals("SIN UEC - DATOS JUICIOS COA", CoactivaControlExcel.nombreHoja(null, usados));
    String repetido = CoactivaControlExcel.nombreHoja("GUAYAQUIL 1", usados);
    assertEquals(true, repetido.length() <= 31 && !repetido.equals("GUAYAQUIL 1 - DATOS JUICIOS COA"));
  }
}
