package com.lexia.api.modules.expedientes.documentos;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class ClasificacionEtiquetaTest {

  private static final List<String> CODIGOS = List.of("CEDULA", "ESCRITURA_ANTECEDENTE");
  private static final Map<String, String> ETIQUETAS =
      Map.of(
          ClasificacionDocumentoService.claveEtiqueta("Cédula de Identidad / Ciudadanía"), "CEDULA",
          ClasificacionDocumentoService.claveEtiqueta("Escritura antecedente"), "ESCRITURA_ANTECEDENTE");

  @Test
  void aceptaCodigoExacto() {
    assertEquals("CEDULA", ClasificacionDocumentoService.normalizar("CEDULA", CODIGOS, ETIQUETAS));
  }

  @Test
  void aceptaEtiquetaSinTildesNiMayusculas() {
    assertEquals(
        "CEDULA",
        ClasificacionDocumentoService.normalizar(
            "  cedula de identidad / ciudadania ", CODIGOS, ETIQUETAS));
  }

  @Test
  void textoDesconocidoVaAOtro() {
    assertEquals(
        ClasificacionDocumentoService.OTRO,
        ClasificacionDocumentoService.normalizar("cedula deudor", CODIGOS, ETIQUETAS));
  }

  @Test
  void sinEtiquetasSigueSiendoListaCerrada() {
    assertEquals(
        ClasificacionDocumentoService.OTRO,
        ClasificacionDocumentoService.normalizar("Escritura antecedente", CODIGOS));
  }
}
