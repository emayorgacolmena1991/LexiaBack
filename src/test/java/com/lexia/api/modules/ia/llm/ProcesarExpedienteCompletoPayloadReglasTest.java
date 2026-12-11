package com.lexia.api.modules.ia.llm;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Ajuste 2: REGLAS_SALIDA obliga a indicar la regla de cada observación (R01–R18 u OTRA). */
class ProcesarExpedienteCompletoPayloadReglasTest {

  @Test
  void reglasSalidaExigeReglaOOtra() {
    String reglas = ProcesarExpedienteCompletoPayload.REGLAS_SALIDA;

    assertTrue(
        reglas.contains(
            "Cada observación indica la regla que la origina; si no corresponde a ninguna, usa OTRA."));
    assertTrue(reglas.contains("código R01–R18 o OTRA"));
  }
}
