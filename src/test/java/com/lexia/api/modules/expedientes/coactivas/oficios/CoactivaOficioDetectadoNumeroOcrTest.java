package com.lexia.api.modules.expedientes.coactivas.oficios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDetectadoService.Detectado;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class CoactivaOficioDetectadoNumeroOcrTest {

  private static final String OCR =
      "\n--- FOJA 120 ---\n"
          + "Texto de una providencia cualquiera.\n"
          + "\n--- FOJA 121 ---\n"
          + "OFICIO No. 00206-2025-AAAA1-GG-EMPRESA-PRUEBA S.A.\n"
          + "Señor gerente, notifíquese.\n"
          + "\n--- FOJA 122 ---\n"
          + "Continuación del oficio anterior.\n"
          + "\n--- FOJA 123 ---\n"
          + "OFICIO No. 00999-2024-BBBB2-GG-OTRA-PRUEBA\n";

  @Test
  void leeElNumeroDelOficioDentroDelRangoDeFojas() {
    Optional<String> numero = CoactivaOficioDetectadoService.numeroDeOficio(OCR, 121, 122);

    assertEquals("00206-2025-AAAA1-GG-EMPRESA-PRUEBA S.A.", numero.orElseThrow());
  }

  @Test
  void noTomaUnNumeroDeUnaFojaFueraDelRango() {
    // La foja 123 tiene otro número, pero el rango 121–122 no la incluye.
    Optional<String> numero = CoactivaOficioDetectadoService.numeroDeOficio(OCR, 121, 122);

    assertTrue(numero.isPresent());
    assertFalse(numero.get().contains("00999"));
  }

  @Test
  void leeElNumeroCuandoEstaEnLaUltimaFojaDelRango() {
    String texto = "\n--- FOJA 10 ---\nSin número aquí.\n\n--- FOJA 11 ---\nOficio Nro. 00007-2026-CCC3-PRUEBA\n";

    Optional<String> numero = CoactivaOficioDetectadoService.numeroDeOficio(texto, 10, 11);

    assertEquals("00007-2026-CCC3-PRUEBA", numero.orElseThrow());
  }

  @Test
  void vacioSiLaLineaNoTieneAnioDeCuatroCifras() {
    String texto = "\n--- FOJA 5 ---\nOFICIO No. ABC-XYZ-SIN-FECHA\n";

    assertEquals(Optional.empty(), CoactivaOficioDetectadoService.numeroDeOficio(texto, 5, 5));
  }

  @Test
  void vacioSiNoHayTextoOFojaInicialNula() {
    assertEquals(Optional.empty(), CoactivaOficioDetectadoService.numeroDeOficio(null, 1, 1));
    assertEquals(Optional.empty(), CoactivaOficioDetectadoService.numeroDeOficio("   ", 1, 1));
    assertEquals(Optional.empty(), CoactivaOficioDetectadoService.numeroDeOficio(OCR, null, null));
  }

  @Test
  void vacioSiLasFojasNoTienenOficio() {
    assertEquals(Optional.empty(), CoactivaOficioDetectadoService.numeroDeOficio(OCR, 120, 120));
  }

  @Test
  void unePorFojasElMismoOficioDetectadoDosVeces() {
    Detectado matriz = new Detectado("OFICIO_SB", null, "Oficio matriz sb", 115, 116, null, false, null);
    Detectado superintendencia =
        new Detectado("OFICIO_SUPERINTENDENCIA", "SB", "Oficio superintendencia bancos", 115, 116, "00205-2025-X", false, "OCR");

    List<Detectado> unidos = CoactivaOficioDetectadoService.unirPorFojas(List.of(matriz, superintendencia));

    assertEquals(1, unidos.size());
    Detectado u = unidos.get(0);
    assertEquals("SB", u.tipo());
    assertEquals("00205-2025-X", u.numero());
    assertEquals("OCR", u.origenNumero());
  }

  @Test
  void noUneOficiosDeFojasDistintas() {
    Detectado sb = new Detectado("OFICIO_SB", "SB", "Oficio SB", 115, 116, "1", false, "IA");
    Detectado seps = new Detectado("OFICIO_SEPS", "SEPS", "Oficio SEPS", 121, 122, "2", false, "IA");

    assertEquals(2, CoactivaOficioDetectadoService.unirPorFojas(List.of(sb, seps)).size());
  }

  @Test
  void noUneSinFojas() {
    Detectado a = new Detectado("OFICIO", "SB", "A", null, null, null, false, null);
    Detectado b = new Detectado("OFICIO", "SB", "B", null, null, null, false, null);

    assertEquals(2, CoactivaOficioDetectadoService.unirPorFojas(List.of(a, b)).size());
  }
}
