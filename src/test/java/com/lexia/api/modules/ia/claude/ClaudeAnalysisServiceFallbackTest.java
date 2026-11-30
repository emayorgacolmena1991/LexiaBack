package com.lexia.api.modules.ia.claude;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** El fallback del system prompt (sin prompt configurado) lleva la misma regla del trámite. */
class ClaudeAnalysisServiceFallbackTest {

  @Test
  void fallbackIncluyeReglaDelTramiteYCodigoReservado() {
    assertThat(ClaudeAnalysisService.EXPEDIENTE_SYSTEM_PROMPT_FALLBACK)
        .contains("CONTEXTO DEL TRÁMITE")
        .contains("AÚN NO EXISTE")
        .contains("ESCRITURA ANTECEDENTE")
        .doesNotContain("DOCUMENTO_DEL_TRAMITE");
  }
}
