package com.lexia.api.modules.expedientes.coactivas.oficios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.LineaItem;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.OficioItem;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Datos ficticios: el Excel sale de la plantilla de las abogadas, con sus hojas, encabezados y formato. */
class CoactivaOficioExportServiceTest {

  private static OficioItem sb(String numero, LocalDate fechaOficio) {
    return new OficioItem(
        UUID.randomUUID(), "SB", 2026, 1, numero, "LEXIA", null, "SUCURSAL FICTICIA", "OFI-01", "PROVINCIA FICTICIA",
        "RETENCIÓN", null, "000-0000-00000", LocalDate.of(2026, 1, 9), null, null, fechaOficio, null, "TRA-001",
        null, null, false, List.of(), false, null, List.of(), List.of(), null, null);
  }

  private static OficioItem embargo() {
    List<LineaItem> lineas = List.of(
        new LineaItem(UUID.randomUUID(), 1, new BigDecimal("150.50"), "BANCO FICTICIO A", "OF-BANCO-1", "CTA-1", "TR-1",
            LocalDate.of(2026, 2, 3), true, "GESTIÓN 1"),
        new LineaItem(UUID.randomUUID(), 2, new BigDecimal("200"), "BANCO FICTICIO B", "OF-BANCO-2", "CTA-2", null,
            null, null, null));
    return new OficioItem(
        UUID.randomUUID(), "EMB", 2026, 2, "0002-2026-MXBM-EMB", "LEXIA", null, "SUCURSAL FICTICIA", "OFI-01", "PROVINCIA FICTICIA",
        "EMBARGO", null, "000-0000-00001", null, null, "CEDULA FICTICIA", LocalDate.of(2026, 2, 1), null, null, null, null,
        false, List.of(), false, null, List.of(), lineas, null, null);
  }

  private static CoactivaOficioService servicioCon(int anio, List<OficioItem> lista) {
    CoactivaOficioService oficios = mock(CoactivaOficioService.class);
    when(oficios.listar(anio, null, null, false)).thenReturn(lista);
    return oficios;
  }

  private static XSSFWorkbook abrir(byte[] bytes) throws Exception {
    return new XSSFWorkbook(new ByteArrayInputStream(bytes));
  }

  /** Índice de la columna cuyo encabezado empieza por el texto dado. */
  private static int columna(Sheet hoja, int filaCabecera, String encabezado) {
    Row r = hoja.getRow(filaCabecera);
    for (int c = 0; c < r.getLastCellNum(); c++) {
      if (r.getCell(c).getStringCellValue().trim().startsWith(encabezado)) {
        return c;
      }
    }
    throw new AssertionError("Sin columna " + encabezado);
  }

  @Test
  void conservaLasSietePestanasDeLaPlantillaConSuAnio() throws Exception {
    CoactivaOficioExportService.Exportacion x =
        new CoactivaOficioExportService(servicioCon(2026, List.of(sb("0001-2026-MXBM-SB", LocalDate.of(2026, 1, 19)))))
            .exportar(2026, null, null);

    assertEquals("NUMERO_DE_OFICIOS_2026.xlsx", x.nombre());
    try (XSSFWorkbook libro = abrir(x.contenido())) {
      assertEquals(7, libro.getNumberOfSheets());
      assertEquals("SB 2026", libro.getSheetName(0));
      assertEquals("SEPS 2026", libro.getSheetName(1));
      assertEquals("LEVANTAMIENTO SEPS Y SB", libro.getSheetName(2));
      assertEquals("EMBARGOS", libro.getSheetName(3));
      assertEquals("MDT 2026", libro.getSheetName(4));
      assertEquals(" ANT, EMOV, ATM, CTE 2026", libro.getSheetName(5));
      assertEquals("EMB. BIENES INMUEBLE", libro.getSheetName(6));
    }
  }

  @Test
  void rellenaLaHojaSinTocarEncabezadoYRespetaFormatoDeLaPlantilla() throws Exception {
    CoactivaOficioExportService.Exportacion x =
        new CoactivaOficioExportService(servicioCon(2026, List.of(sb("0001-2026-MXBM-SB", LocalDate.of(2026, 1, 19)))))
            .exportar(2026, null, null);

    try (XSSFWorkbook libro = abrir(x.contenido())) {
      Sheet sb = libro.getSheetAt(0);
      assertEquals("OFICIOS SUPERINTENDENCIA DE BANCOS", sb.getRow(0).getCell(0).getStringCellValue());
      assertEquals("NRO. OFICIO", sb.getRow(1).getCell(1).getStringCellValue());

      Row dato = sb.getRow(2);
      assertEquals(1.0, dato.getCell(0).getNumericCellValue());
      assertEquals("0001-2026-MXBM-SB", dato.getCell(1).getStringCellValue());
      int colFecha = columna(sb, 1, "FECHA DE OFICIO");
      Cell fecha = dato.getCell(colFecha);
      assertEquals(LocalDate.of(2026, 1, 19), fecha.getLocalDateTimeCellValue().toLocalDate());
      assertEquals("dd/mm/yyyy", fecha.getCellStyle().getDataFormatString());
      assertEquals("Arial", ((XSSFCellStyle) dato.getCell(1).getCellStyle()).getFont().getFontName());

      CellStyle cabecera = sb.getRow(1).getCell(1).getCellStyle();
      assertEquals("FFD9D2E9", ((XSSFCellStyle) cabecera).getFillForegroundXSSFColor().getARGBHex());
    }
  }

  @Test
  void embargoEscribeUnaFilaPorLineaConItemCorrelativo() throws Exception {
    CoactivaOficioExportService.Exportacion x =
        new CoactivaOficioExportService(servicioCon(2026, List.of(embargo()))).exportar(2026, null, null);

    try (XSSFWorkbook libro = abrir(x.contenido())) {
      Sheet emb = libro.getSheetAt(3);
      assertEquals("ITEM", emb.getRow(0).getCell(0).getStringCellValue());
      assertEquals(1.0, emb.getRow(1).getCell(0).getNumericCellValue());
      assertEquals(2.0, emb.getRow(2).getCell(0).getNumericCellValue());
      int colMonto = columna(emb, 0, "MONTO DEL EMBARGO");
      assertEquals(150.5, emb.getRow(1).getCell(colMonto).getNumericCellValue());
      int colOficioBanco = columna(emb, 0, "NUMERO DE OFICIO");
      assertEquals("OF-BANCO-2", emb.getRow(2).getCell(colOficioBanco).getStringCellValue());
      int colTransferidos = columna(emb, 0, "FUERON TRANSFERIDOS");
      assertEquals("SI", emb.getRow(1).getCell(colTransferidos).getStringCellValue());
      assertEquals("", emb.getRow(2).getCell(colTransferidos).getStringCellValue());
    }
  }

  @Test
  void transitoVaSolaConSuNombreYFiltraLaHoja() throws Exception {
    CoactivaOficioExportService.Exportacion x =
        new CoactivaOficioExportService(servicioCon(2026, List.of(sb("0001-2026-MXBM-SB", LocalDate.of(2026, 1, 19)))))
            .exportar(2026, null, "TRANSITO");

    assertEquals("OFICIOS_ANT-EMOV-ATM-CTE_2026.xlsx", x.nombre());
    try (XSSFWorkbook libro = abrir(x.contenido())) {
      assertEquals(1, libro.getNumberOfSheets());
      assertEquals(" ANT, EMOV, ATM, CTE 2026", libro.getSheetName(0));
      assertEquals("NRO. OFICIO", libro.getSheetAt(0).getRow(1).getCell(1).getStringCellValue());
    }
  }

  @Test
  void individualSoloDeSBConservaLaHojaSB() throws Exception {
    CoactivaOficioExportService.Exportacion x =
        new CoactivaOficioExportService(servicioCon(2026, List.of(sb("0001-2026-MXBM-SB", LocalDate.of(2026, 1, 19)))))
            .exportar(2026, null, "SB");

    assertEquals("OFICIOS_SB_2026.xlsx", x.nombre());
    try (XSSFWorkbook libro = abrir(x.contenido())) {
      assertEquals(1, libro.getNumberOfSheets());
      assertEquals("0001-2026-MXBM-SB", libro.getSheetAt(0).getRow(2).getCell(1).getStringCellValue());
    }
  }

  @Test
  void cambiaElAnioDeLasHojasSegunElAnioFiltrado() throws Exception {
    CoactivaOficioExportService.Exportacion x =
        new CoactivaOficioExportService(servicioCon(2027, List.of())).exportar(2027, null, null);

    try (XSSFWorkbook libro = abrir(x.contenido())) {
      assertEquals("SB 2027", libro.getSheetName(0));
      assertEquals(" ANT, EMOV, ATM, CTE 2027", libro.getSheetName(5));
      assertEquals("EMBARGOS", libro.getSheetName(3));
    }
  }

  @Test
  void pestanaDesconocidaEsBadRequest() {
    CoactivaOficioExportService servicio = new CoactivaOficioExportService(servicioCon(2026, List.of()));
    ResponseStatusException e = assertThrows(ResponseStatusException.class, () -> servicio.exportar(2026, null, "XYZ"));
    assertEquals(HttpStatus.BAD_REQUEST, e.getStatusCode());
  }

  @Test
  void todasLasColumnasDeLaPlantillaTienenCampoConocido() throws Exception {
    try (InputStream in = new ClassPathResource(CoactivaOficioExportService.PLANTILLA).getInputStream();
        XSSFWorkbook libro = new XSSFWorkbook(in)) {
      for (Sheet hoja : libro) {
        Row cabecera = hoja.getRow(0).getCell(0).getStringCellValue().equals("ITEM") ? hoja.getRow(0) : hoja.getRow(1);
        for (Cell c : cabecera) {
          // Celdas vacías con estilo (p. ej. al final de EMBARGOS) no son columnas.
          if (c.getStringCellValue().isBlank()) {
            continue;
          }
          assertNotNull(
              CoactivaOficioExportService.Campo.de(c.getStringCellValue()),
              "Encabezado sin campo en " + hoja.getSheetName() + ": " + c.getStringCellValue());
        }
        assertTrue(cabecera.getLastCellNum() > 0);
      }
    }
  }
}
