package com.lexia.api.modules.ia.llm;

import static org.assertj.core.api.Assertions.assertThat;

import com.lexia.api.modules.ia.llm.AnalisisDocumentoService.ExtraccionExpedienteCompleto;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DatosExtraidos;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Dictamen;
import java.util.List;
import org.junit.jupiter.api.Test;

/** ok() no debe perder campos del dictamen (validaciones) al normalizar el estado. */
class AnalisisDocumentoServiceOkTest {

  @Test
  void okConservaValidacionesDelDictamen() {
    Dictamen dictamen =
        new Dictamen("aprobado", "Todo bien", List.of(), List.of("Avalúo vigente", "Sin gravámenes"));

    ExtraccionExpedienteCompleto extraccion =
        ExtraccionExpedienteCompleto.ok(
            new ProcesarExpedienteCompletoPayload(
                List.of(), new DatosExtraidos(null, null, null), dictamen));

    assertThat(extraccion.estado()).isEqualTo("OK");
    assertThat(extraccion.payload().dictamen().estado()).isEqualTo("APPROVED");
    assertThat(extraccion.payload().dictamen().validaciones())
        .containsExactly("Avalúo vigente", "Sin gravámenes");
  }
}
