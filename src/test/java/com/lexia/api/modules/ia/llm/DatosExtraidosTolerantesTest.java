package com.lexia.api.modules.ia.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DatosExtraidos;
import org.junit.jupiter.api.Test;

class DatosExtraidosTolerantesTest {

  private final ObjectMapper json = new ObjectMapper();

  @Test
  void textoDondeVaUnObjetoSeIgnoraSinFallar() throws Exception {
    DatosExtraidos d = json.readValue("\"no hay datos consolidados\"", DatosExtraidos.class);

    assertNotNull(d);
    assertNull(d.comprador());
    assertNull(d.vendedor());
    assertEquals(0, d.compradores().size());
    assertEquals(0, d.vendedores().size());
  }

  @Test
  void objetoNormalSigueLeyendoLasPersonas() throws Exception {
    DatosExtraidos d =
        json.readValue(
            "{\"comprador\":{\"nombres\":\"X\"},\"vendedor\":{\"nombres\":\"Y\"}}", DatosExtraidos.class);

    assertEquals("X", d.comprador().nombres());
    assertEquals("Y", d.vendedor().nombres());
    assertEquals(1, d.compradores().size());
  }
}
