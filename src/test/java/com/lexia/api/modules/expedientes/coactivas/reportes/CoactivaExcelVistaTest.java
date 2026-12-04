package com.lexia.api.modules.expedientes.coactivas.reportes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaExcelVista.Cabecera;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaExcelVista.Hoja;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizExcel.Fila;
import java.io.InputStream;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

class CoactivaExcelVistaTest {

  @Test
  void leeLaMatrizComoSeVeEnExcel() throws Exception {
    Fila fila =
        new Fila(
            "0680241189", "ZONAL 4", "MANTA (AG.)", "MANTA 1", "PEREZ JUAN", null, "ESTUDIO PRUEBA",
            "068-2020-00178", "MEDIDAS CAUTELARES", LocalDate.of(2026, 5, 10), null, null, false, null, null, null,
            LocalDate.of(2023, 1, 4), null, null, null,
            Set.of(CoactivaMatrizExcel.COL_ZONAL, CoactivaMatrizExcel.COL_AUTO_PAGO));
    byte[] bytes;
    try (InputStream plantilla = new ClassPathResource(CoactivaMatrizExcel.PLANTILLA).getInputStream()) {
      bytes = CoactivaMatrizExcel.generar(plantilla, List.of(fila), List.of());
    }

    var vista =
        CoactivaExcelVista.leer(
            "INFORME.xlsx", bytes, Map.of(CoactivaMatrizExcel.HOJA, 3, CoactivaMatrizExcel.HOJA_INTERVINIENTES, 1), 3);

    assertEquals(List.of("BASE GENERAL", "INTERVINIENTES"), vista.hojas().stream().map(Hoja::nombre).toList());
    Hoja base = vista.hojas().get(0);
    // Cabecera: 3 filas; la primera celda es «DETALLE», combinada A1:H2.
    assertEquals(3, base.cabecera().size());
    Cabecera detalle = base.cabecera().get(0).get(0);
    assertEquals("DETALLE", detalle.v());
    assertEquals(8, detalle.colspan());
    assertEquals(2, detalle.rowspan());
    // La fila 3 tiene un nombre por columna (45 con las dos de control).
    assertEquals(45, base.cabecera().get(2).size());
    assertEquals("OPERACIÓN", base.cabecera().get(2).get(0).v());

    assertEquals(1, base.totalFilas());
    assertFalse(base.recortada());
    var r = base.filas().get(0);
    assertEquals(45, r.size());
    assertEquals("0680241189", r.get(CoactivaMatrizExcel.COL_OPERACION).v());
    assertTrue(r.get(CoactivaMatrizExcel.COL_ZONAL).ia());
    assertTrue(r.get(CoactivaMatrizExcel.COL_AUTO_PAGO).ia());
    assertEquals("04/01/2023", r.get(CoactivaMatrizExcel.COL_AUTO_PAGO).v());
    assertFalse(r.get(CoactivaMatrizExcel.COL_OPERACION).ia());
    assertEquals("NO", r.get(CoactivaMatrizExcel.COL_CITACION).v());
  }
}
