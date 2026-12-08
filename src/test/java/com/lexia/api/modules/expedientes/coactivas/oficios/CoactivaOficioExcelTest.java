package com.lexia.api.modules.expedientes.coactivas.oficios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioExcel.Oficio;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

/** Lectura de la matriz de oficios: números, fechas escritas a mano, grupos, repetidos. */
class CoactivaOficioExcelTest {

  private static final LocalDate HOY = LocalDate.of(2026, 12, 7);

  @Test
  void numeroConEspaciosSeNormaliza() {
    CoactivaOficioNumero n = CoactivaOficioNumero.leer(" 0002- 2026-MXBM-SEPS-BANECUADOR B.P. ").orElseThrow();
    assertEquals(2, n.secuencial());
    assertEquals(2026, n.anio());
    assertEquals("MXBM", n.siglas());
    assertEquals("SEPS", n.tipo());
    assertEquals("BANECUADOR B.P.", n.entidad());
    assertEquals("0002-2026-MXBM-SEPS-BANECUADOR B.P.", n.texto());
    assertTrue(CoactivaOficioNumero.leer("OFICIO 12").isEmpty());
    assertTrue(CoactivaOficioNumero.leer("0000-2026-MXBM-SB-X").isEmpty());
    assertEquals("0123-2027-ABC-EMB-BANCO X", CoactivaOficioNumero.formatear(123, 2027, "ABC", "EMB", "BANCO X"));
  }

  @Test
  void fechasEscritasAMano() {
    List<String> motivos = new java.util.ArrayList<>();
    assertEquals(LocalDate.of(2026, 1, 27), CoactivaOficioExcel.fecha("27/1/2026", "x", 3, HOY, motivos));
    assertEquals(LocalDate.of(2026, 1, 22), CoactivaOficioExcel.fecha("22/01/26 PARTE 3", "x", 3, HOY, motivos));
    assertEquals(LocalDate.of(2026, 10, 1), CoactivaOficioExcel.fecha("01 de octubre del 2026", "x", 3, HOY, motivos));
    assertEquals(LocalDate.of(2026, 7, 2), CoactivaOficioExcel.fecha("46205", "x", 3, HOY, motivos));
    assertTrue(motivos.isEmpty());
    assertNull(CoactivaOficioExcel.fecha("11/0226", "envío", 9, HOY, motivos));
    assertEquals(LocalDate.of(2026, 12, 25), CoactivaOficioExcel.fecha(LocalDate.of(2026, 12, 25), "providencia", 4, HOY, motivos));
    assertEquals(2, motivos.size());
    assertTrue(motivos.get(0).contains("ilegible") && motivos.get(0).contains("11/0226"));
    assertTrue(motivos.get(1).contains("futura"));
    assertEquals("PARTE 2", CoactivaOficioExcel.parte("22/01/2026 parte 2 "));
  }

  @Test
  void pestanasYCabeceras() {
    assertEquals("SB", CoactivaOficioExcel.tipoDePestana("SB 2026"));
    assertEquals("SEPS", CoactivaOficioExcel.tipoDePestana("SEPS 2026"));
    assertEquals("LEV", CoactivaOficioExcel.tipoDePestana("LEVANTAMIENTO SEPS Y SB"));
    assertEquals("EMB", CoactivaOficioExcel.tipoDePestana("EMBARGOS"));
    assertEquals("EBI", CoactivaOficioExcel.tipoDePestana("EMB. BIENES INMUEBLE"));
    assertEquals("TRANSITO", CoactivaOficioExcel.tipoDePestana(" ANT, EMOV, ATM, CTE 2026"));
    assertEquals("MDT", CoactivaOficioExcel.tipoDePestana("MDT 2026"));
    assertNull(CoactivaOficioExcel.tipoDePestana("Hoja1"));
    assertTrue(CoactivaOficioExcel.tipoEsperado("TRANSITO", "ATM"));
    assertFalse(CoactivaOficioExcel.tipoEsperado("LEV", "SB"));
    assertEquals("0912345678", CoactivaOficioExcel.cedula("912345678"));
  }

  @Test
  void matrizCompleta() throws Exception {
    byte[] xlsx;
    try (XSSFWorkbook wb = new XSSFWorkbook(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      CellStyle fecha = wb.createCellStyle();
      fecha.setDataFormat(wb.getCreationHelper().createDataFormat().getFormat("dd/mm/yyyy"));

      Sheet sb = wb.createSheet("SB 2026");
      fila(sb, 0, fecha, "OFICIOS SUPERINTENDENCIA DE BANCOS");
      fila(sb, 1, fecha, "ITEM", "NRO. OFICIO", "NUMERO DE PROCESO/FECHA PROVIDENCIA", "OBJETIVO DE LA MEDIDA CAUTELAR",
          "SUCURSAL", "PROVINCIA", "NUMERO DE TRAMITE", "FECHA DE OFICIO ", "FECHA DE ENVIO A SB");
      fila(sb, 2, fecha, 1.0, "0001-2026-MXBM-SB-BANECUADOR B.P.", LocalDate.of(2026, 1, 9), "RETENCION", "PORTOVIEJO", "MANABI", 1239742.0, null, LocalDate.of(2026, 1, 19));
      fila(sb, 3, fecha, 2.0, "0001-2026-MXBM-SB-BANECUADOR B.P.", LocalDate.of(2026, 1, 13), "RETENCION", "MANTA", "MANABI", 1239750.0, null, LocalDate.of(2026, 1, 19));
      fila(sb, 4, fecha, 3.0, "0002- 2026-MXBM-SB-BANECUADOR B.P.", "076-2023-00148", "RETENCION", "MANTA", "MANABI", null, null, "11/0226");
      fila(sb, 5, fecha, 4.0, "0003- 2026-MXBM-SB-BANECUADOR B.P.", "22/01/2026 PARTE 1", "RETENCION", "GUAYAQUIL 2", "GUAYAS");
      fila(sb, 6, fecha, 5.0, "0004- 2026-MXBM-SB-BANECUADOR B.P.");
      fila(sb, 7, fecha, 6.0, "OFICIO SIN NUMERO");

      Sheet emb = wb.createSheet("EMBARGOS");
      fila(emb, 0, fecha, "ITEM", "NRO. OFICIO", "NUMERO DE PROCESO", "COACTIVADO", "CEDULA ", "OBJETIVO DE LA MEDIDA CAUTELAR",
          "MONTO DEL EMBARGO", "ENTIDAD FINANCIERA", "NUMERO DE OFICIO", "NUMERO DE CUENTA", "SUCURSAL", "PROVINCIA",
          "N. DE TRAMITE", "FECHA DE OFICIO ", "FECHA DE ENVIO ", "FUERON TRANSFERIDOS LOS VALORES", "GESTIONES");
      fila(emb, 1, fecha, 1.0, "0025- 2026-MXBM-EMB-BANECUADOR B.P.", "070-2019-00144", "PERSONA UNO", 912345678.0, "EMBARGO",
          116.76, "BANCO PICHINCHA", "OJ-01-2026-RPA-1", "9999999901", "PORTOVIEJO", "MANABI", 1268093.0, null,
          LocalDate.of(2026, 1, 26), "SI", "COBRADO", "ANEXADO");
      fila(emb, 2, fecha, 2.0, "0025- 2026-MXBM-EMB-BANECUADOR B.P.", "070-2019-00144", "PERSONA UNO", 912345678.0, "EMBARGO",
          "20.5", "BANCO GUAYAQUIL", null, "123", "PORTOVIEJO", "MANABI", 1268093.0, null, LocalDate.of(2026, 1, 26), "NO");

      Sheet lev = wb.createSheet("LEVANTAMIENTO SEPS Y SB");
      fila(lev, 0, fecha, "OFICIOS");
      fila(lev, 1, fecha, "ITEM", "NRO. OFICIO", "NUMERO DE PROCESO/FECHA PROVIDENCIA", "OBJETIVO DE LA MEDIDA CAUTELAR",
          "COACTIVADO", "CEDULA", "SUCURSAL");
      fila(lev, 2, fecha, 1.0, "0002-2026-MXBM-SB-BANECUADOR B.P.", "068-2023-00107", "LEVANTAMIENTO", "PERSONA DOS", 1311551988.0, "PORTOVIEJO");

      wb.createSheet("Hoja1");
      wb.write(out);
      xlsx = out.toByteArray();
    }

    CoactivaOficioExcel.Lectura l = CoactivaOficioExcel.leer(xlsx, HOY);
    assertEquals(List.of("Hoja1"), l.pestanasIgnoradas());
    assertEquals(1, l.descartadas().size());
    assertTrue(l.descartadas().get(0).motivo().contains("OFICIO SIN NUMERO"));

    List<Oficio> sbs = l.oficios().stream().filter(o -> o.pestana().equals("SB 2026")).toList();
    assertEquals(5, sbs.size());
    // 0001 en Portoviejo y en Manta: dos oficios, los dos a revisión.
    assertTrue(sbs.get(0).motivos().get(0).startsWith("Número repetido"));
    assertTrue(sbs.get(1).motivos().get(0).startsWith("Número repetido"));
    assertEquals("1239742", sbs.get(0).tramite());
    assertEquals(LocalDate.of(2026, 1, 9), sbs.get(0).fechaProvidencia());
    assertEquals("SB 2026|0001-2026-MXBM-SB-BANECUADOR B.P.|PORTOVIEJO|1", sbs.get(0).clave());

    Oficio juicio = sbs.get(2);
    assertEquals("0002-2026-MXBM-SB-BANECUADOR B.P.", juicio.numero().texto());
    assertEquals(java.util.Set.of("076-2023-00148"), juicio.juicios());
    assertNull(juicio.fechaProvidencia());
    assertTrue(juicio.motivos().stream().anyMatch(m -> m.contains("ilegible")));
    // Mismo 0002-SB en la pestaña de levantamientos: repetido y de otro tipo.
    assertTrue(juicio.motivos().stream().anyMatch(m -> m.startsWith("Número repetido")));

    Oficio parte = sbs.get(3);
    assertEquals(LocalDate.of(2026, 1, 22), parte.fechaProvidencia());
    assertEquals("PARTE 1", parte.parte());
    assertFalse(parte.soloNumero());
    assertTrue(sbs.get(4).soloNumero());

    Oficio embargo = l.oficios().stream().filter(o -> o.pestana().equals("EMBARGOS")).findFirst().orElseThrow();
    assertEquals(List.of(2, 3), embargo.filas());
    assertEquals(2, embargo.lineas().size());
    assertEquals(new BigDecimal("116.76"), embargo.lineas().get(0).monto());
    assertEquals(Boolean.TRUE, embargo.lineas().get(0).transferido());
    assertEquals("COBRADO · ANEXADO", embargo.lineas().get(0).gestion());
    assertEquals(new BigDecimal("20.50"), embargo.lineas().get(1).monto());
    assertEquals(Boolean.FALSE, embargo.lineas().get(1).transferido());
    assertEquals("0912345678", embargo.cedula());
    assertEquals("BANCO PICHINCHA", embargo.entidadDestino());
    assertTrue(embargo.motivos().isEmpty());

    Oficio lev = l.oficios().stream().filter(o -> o.pestana().startsWith("LEV")).findFirst().orElseThrow();
    assertTrue(lev.motivos().stream().anyMatch(m -> m.startsWith("Número de tipo SB")));
  }

  private static void fila(Sheet hoja, int r, CellStyle fecha, Object... valores) {
    Row row = hoja.createRow(r);
    for (int c = 0; c < valores.length; c++) {
      Object v = valores[c];
      if (v == null) continue;
      var cell = row.createCell(c);
      if (v instanceof LocalDate d) {
        cell.setCellValue(d);
        cell.setCellStyle(fecha);
      } else if (v instanceof Double n) {
        cell.setCellValue(n);
      } else {
        cell.setCellValue(v.toString());
      }
    }
  }
}
