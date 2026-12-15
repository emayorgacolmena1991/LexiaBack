package com.lexia.api.modules.ia.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ReglasCotejoServicePrefijoTest {

  @Test
  void prefijoNombraLaCondicionEnPalabras() {
    assertEquals(
        "Aplica solo si propiedad horizontal; revisa el expediente: si lo muestra, reporta la observación; si no, no la menciones. ",
        ReglasCotejoService.prefijoCondicion(new String[] {"PROPIEDAD_HORIZONTAL"}));
  }

  @Test
  void prefijoUneVariasCondicionesConO() {
    assertEquals(
        "Aplica solo si herederos o comparece con poder; revisa el expediente: si lo muestra, reporta la observación; si no, no la menciones. ",
        ReglasCotejoService.prefijoCondicion(new String[] {"HEREDEROS", "COMPARECE_CON_PODER"}));
  }
}
