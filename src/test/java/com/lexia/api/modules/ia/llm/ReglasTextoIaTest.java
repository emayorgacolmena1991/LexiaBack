package com.lexia.api.modules.ia.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** Falsas alarmas: el texto de reglas que va a la IA no incluye lo que calcula Java. */
class ReglasTextoIaTest {

  @Test
  void quitaSoloLasFrasesQueEmpiezanConElSistema() {
    String texto =
        "Nombres completos iguales en cédula y papeleta. Observa solo diferencias de fondo. "
            + "El sistema verifica el dígito verificador.";

    assertEquals(
        "Nombres completos iguales en cédula y papeleta. Observa solo diferencias de fondo.",
        ExpedienteCompletoLlmService.textoParaIa(texto));
  }

  @Test
  void textoDeTodasLasReglasNoContieneElSistema() {
    for (ReglasCotejoDobleEval.Fila regla : ReglasCotejoDobleEval.REGLAS) {
      String paraIa = ExpedienteCompletoLlmService.textoParaIa(regla.texto());
      assertFalse(paraIa.contains("El sistema"), regla.codigo() + " conserva 'El sistema'");
      assertTrue(paraIa.length() > 0, regla.codigo() + " quedó vacía");
    }
  }

  @Test
  void promptBasePideNoCalcularNiDudarDeFondo() throws IOException {
    String yml = Files.readString(Path.of("src/main/resources/application.yml"));

    assertTrue(
        yml.contains(
            "No calcules montos, límites, áreas máximas ni vigencias: el sistema los calcula. "
                + "Cuando dudes si algo es una diferencia de fondo, no lo observes."));
  }
}
