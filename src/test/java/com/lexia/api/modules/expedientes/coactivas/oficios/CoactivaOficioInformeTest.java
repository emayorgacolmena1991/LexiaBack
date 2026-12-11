package com.lexia.api.modules.expedientes.coactivas.oficios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioInforme.Columnas;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioInforme.Vinculo;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Columnas P-AC: el oficio más reciente de cada grupo, sin levantamientos; sugeridos marcados. */
class CoactivaOficioInformeTest {

  private static final UUID TENANT = UUID.randomUUID();

  static CoactivaOficio oficio(String tipo, int sec, String objetivo, String destino, LocalDate envio, String tramite) {
    CoactivaOficio o =
        CoactivaOficio.create(TENANT, new CoactivaOficioNumero(sec, 2026, "MXBM", tipo, "BANECUADOR B.P."), null, CoactivaOficio.IMPORTADO, null);
    o.datosNuevos(null, null, objetivo, destino, null, null);
    o.editar(tramite, envio, null, null, null);
    return o;
  }

  @Test
  void elMasRecienteDeCadaGrupo() {
    CoactivaOficio sbViejo = oficio("SB", 1, "RETENCION", null, LocalDate.of(2026, 1, 19), "111");
    CoactivaOficio sbNuevo = oficio("SB", 9, "RETENCION", null, LocalDate.of(2026, 3, 2), "999");
    CoactivaOficio levSb = oficio("SB", 20, "LEVANTAMIENTO", null, LocalDate.of(2026, 5, 1), "LEV");
    CoactivaOficio seps = oficio("SEPS", 3, "RETENCIÓN", null, LocalDate.of(2026, 1, 20), "SEPS-1");
    CoactivaOficio atm = oficio("ATM", 1, "PROHIBICIÓN", null, LocalDate.of(2026, 5, 11), null);
    atm.editar(null, LocalDate.of(2026, 5, 11), "EPMTMG-1-OF", LocalDate.of(2026, 6, 1), null);
    CoactivaOficio policia = oficio("EBI", 1, "EMBARGO BIEN INMUEBLE", "POLICIA NACIONAL", LocalDate.of(2026, 4, 1), null);
    CoactivaOficio registro = oficio("EBI", 2, "EMBARGO BIEN INMUEBLE", "REGISTRADOR DE LA PROPIEDAD DEL CANTÓN SUCRE", null, null);

    Columnas c =
        CoactivaOficioInforme.columnas(
            List.of(
                new Vinculo(sbViejo, false), new Vinculo(sbNuevo, false), new Vinculo(levSb, false),
                new Vinculo(seps, true), new Vinculo(atm, false), new Vinculo(policia, false), new Vinculo(registro, false)));

    assertEquals("0009-2026-MXBM-SB-BANECUADOR B.P.", c.valores().get(15)); // P
    assertEquals(LocalDate.of(2026, 3, 2), c.valores().get(16)); // Q
    assertEquals("999", c.valores().get(17)); // R
    assertEquals("SEPS-1", c.valores().get(20)); // U
    assertEquals(Set.of(18, 19, 20), c.sugeridas()); // SEPS sugerido: S, T, U en amarillo
    assertEquals("EPMTMG-1-OF", c.valores().get(23)); // X
    assertEquals(LocalDate.of(2026, 6, 1), c.valores().get(24)); // Y
    assertEquals("0002-2026-MXBM-EBI-BANECUADOR B.P.", c.valores().get(25)); // Z: solo el del registrador
    assertFalse(c.valores().containsKey(26)); // AA sin fecha
    assertFalse(c.valores().containsKey(27)); // AB manual
  }

  @Test
  void confirmadoGanaASugeridoAunqueSeaMasViejo() {
    CoactivaOficio confirmado = oficio("SB", 1, "RETENCION", null, LocalDate.of(2026, 1, 19), "111");
    CoactivaOficio sugerido = oficio("SB", 2, "RETENCION", null, LocalDate.of(2026, 3, 2), "222");
    Columnas c = CoactivaOficioInforme.columnas(List.of(new Vinculo(sugerido, true), new Vinculo(confirmado, false)));
    assertEquals("111", c.valores().get(17));
    assertTrue(c.sugeridas().isEmpty());
  }

  @Test
  void fechaDeReferencia() {
    CoactivaOficio sinFechas = oficio("SB", 1, null, null, null, null);
    assertEquals(LocalDate.of(2026, 1, 1), CoactivaOficioInforme.fechaReferencia(sinFechas));
  }
}
