package com.lexia.api.modules.ia.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Contexto por producto que se inyecta en PROMPT_COTEJO_BASE (siempre presente en cotejo). */
class ContextoProductoCotejoTest {

  @Test
  void hipotecaBiessDiceQueLaHipotecaVigenteEsEsperada() {
    String bloque = ExpedienteCompletoLlmService.contextoProducto("VIV_HIPOTECADA_BIESS");

    assertTrue(bloque.startsWith("<contexto_producto>\n"));
    assertTrue(bloque.contains("se cancela con este crédito"));
    assertTrue(bloque.endsWith("\n</contexto_producto>"));
  }

  @Test
  void sustitucionDiceQueNoHayVendedor() {
    String bloque = ExpedienteCompletoLlmService.contextoProducto("SUSTITUCION_HIPOTECA");

    assertTrue(bloque.contains("no hay compraventa ni vendedor"));
  }

  @Test
  void viviendaTerminadaYTerrenoUsanCompraventaConstruida() {
    for (String producto :
        new String[] {
          "VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID",
          "VIV_TERMINADA_COMPANIA", "TERRENO_Y_VIVIENDA"
        }) {
      assertTrue(
          ExpedienteCompletoLlmService.contextoProducto(producto)
              .contains("libre de gravámenes al firmar"),
          producto);
    }
  }

  @Test
  void productoSinContextoDevuelveVacio() {
    assertEquals("", ExpedienteCompletoLlmService.contextoProducto("PRODUCTO_INEXISTENTE"));
    assertEquals("", ExpedienteCompletoLlmService.contextoProducto(null));
    assertFalse(ExpedienteCompletoLlmService.contextoProducto("VIV_TERMINADA_IND").isEmpty());
  }
}
