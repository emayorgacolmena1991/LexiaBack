package com.lexia.api.modules.expedientes.coactivas.reportes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizExcel.Fila;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** P-AC del informe desde los oficios; la foto del informe los conserva y las viejas salen en NO. */
class CoactivaInformeOficiosTest {

  private static Fila fila(Map<Integer, Object> oficios) {
    return new Fila(
        "0760000101", "ZONAL 4", "Manta", "MANTA 1", "CLIENTE", "DELEGADO", "ESTUDIO", "076-2024-00001", "MEDIDAS CAUTELARES",
        LocalDate.of(2026, 11, 20), null, null, false, null, null, null, null, null, null, null, Set.of(19), oficios);
  }

  @Test
  void columnasDeOficios() {
    Object[] v =
        CoactivaMatrizExcel.valores(
            fila(Map.of(15, "0009-2026-MXBM-SB-BANECUADOR B.P.", 16, LocalDate.of(2026, 3, 2), 17, "1239742", 44, "fuera")));
    assertEquals("0009-2026-MXBM-SB-BANECUADOR B.P.", v[15]);
    assertEquals(LocalDate.of(2026, 3, 2), v[16]);
    assertEquals("1239742", v[17]);
    assertEquals(CoactivaMatrizExcel.NO, v[18]); // sin SEPS
    assertEquals(CoactivaMatrizExcel.NO, v[28]);
    assertEquals(null, v[44]); // fuera de P-AC no se escribe
  }

  @Test
  void fotoConservaOficiosYLasViejasSalenVacias() {
    Fila f = fila(Map.of(15, "0009-2026-MXBM-SB-BANECUADOR B.P.", 16, LocalDate.of(2026, 3, 2), 17, "1239742"));
    Fila leida = CoactivaInformeFoto.leer(CoactivaInformeFoto.escribir(List.of(f))).get(0);
    assertEquals(f.oficios(), leida.oficios());
    assertEquals(Set.of(19), leida.columnasIa());

    // Foto anterior a los oficios: P-AC vacíos (no NO) hasta actualizar la oficina.
    Fila vieja = CoactivaInformeFoto.leer("[{\"juicio\":\"076-2024-00001\",\"columnasIa\":[]}]").get(0);
    assertNull(vieja.oficios());
    Object[] vv = CoactivaMatrizExcel.valores(vieja);
    assertNull(vv[15]);
    assertNull(vv[28]);
    // Oficina ya actualizada sin oficios: P-AC en NO.
    Fila sinOficios = fila(Map.of());
    Fila leidaSinOficios = CoactivaInformeFoto.leer(CoactivaInformeFoto.escribir(List.of(sinOficios))).get(0);
    assertEquals(CoactivaMatrizExcel.NO, CoactivaMatrizExcel.valores(leidaSinOficios)[15]);
  }
}
