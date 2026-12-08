package com.lexia.api.modules.expedientes.coactivas.oficios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.OficioItem;
import java.io.ByteArrayInputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class CoactivaOficioExportServiceTest {

  @Test
  void exportaLasSietePestanasConLaCabeceraDeLaMatriz() throws Exception {
    CoactivaOficioService oficios = mock(CoactivaOficioService.class);
    OficioItem sb = new OficioItem(
        UUID.randomUUID(), "SB", 2026, 1, "0001-2026-MXBM-SB-BANECUADOR B.P.", "LEXIA", null, "MANTA", "MNT", "MANABI",
        "RETENCION", null, "068-2020-00001", LocalDate.of(2026, 1, 9), null, null, LocalDate.of(2026, 1, 19), null, "123",
        null, null, false, List.of(), false, null, List.of(), List.of());
    when(oficios.listar(2026, null, null, false)).thenReturn(List.of(sb));

    byte[] bytes = new CoactivaOficioExportService(oficios).exportar(2026, null);

    try (XSSFWorkbook libro = new XSSFWorkbook(new ByteArrayInputStream(bytes))) {
      assertEquals(7, libro.getNumberOfSheets());
      assertEquals("SB 2026", libro.getSheetName(0));
      assertEquals("EMB. BIENES INMUEBLE", libro.getSheetName(6));
      Sheet sb2026 = libro.getSheetAt(0);
      assertEquals("OFICIOS SUPERINTENDENCIA DE BANCOS", sb2026.getRow(0).getCell(0).getStringCellValue());
      assertEquals("NRO. OFICIO", sb2026.getRow(1).getCell(1).getStringCellValue());
      assertEquals("0001-2026-MXBM-SB-BANECUADOR B.P.", sb2026.getRow(2).getCell(1).getStringCellValue());
    }
  }
}
