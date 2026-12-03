package com.lexia.api.modules.expedientes.minutas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class InmuebleCanonicoTest {

  @Test
  void historiaDeDominioGanaAlAvaluoYDejaObservacionDeDiscrepancia() {
    var resultado =
        InmuebleCanonico.resolver(
            List.of(
                new InmuebleCanonico.Fuente("AVALUO", "av1", Map.of("lindero_norte", "Calle B")),
                new InmuebleCanonico.Fuente(
                    "HISTORIA_DOMINIO", "hd1", Map.of("lindero_norte", "Calle A"))));

    assertEquals("Calle A", resultado.campos().get("lindero_norte").valor());
    assertEquals("hd1", resultado.campos().get("lindero_norte").fuenteDocumentoId());
    assertEquals(1, resultado.observaciones().size());
    assertTrue(resultado.observaciones().get(0).contains("lindero_norte"));
  }

  @Test
  void sinDatoEnLaPrioridadAlta_usaElSiguienteConSuFuente() {
    var resultado =
        InmuebleCanonico.resolver(
            List.of(
                new InmuebleCanonico.Fuente("HISTORIA_DOMINIO", "hd1", Map.of("lindero_norte", " ")),
                new InmuebleCanonico.Fuente(
                    "AVALUO", "av1", Map.of("superficie_m2", "120.50"))));

    assertNull(resultado.campos().get("lindero_norte"));
    assertEquals("120.50", resultado.campos().get("superficie_m2").valor());
    assertEquals("av1", resultado.campos().get("superficie_m2").fuenteDocumentoId());
    assertTrue(resultado.observaciones().isEmpty());
  }

  @Test
  void mismoValorConOtraCapitalizacionNoGeneraObservacion() {
    var resultado =
        InmuebleCanonico.resolver(
            List.of(
                new InmuebleCanonico.Fuente(
                    "HISTORIA_DOMINIO", "hd1", Map.of("canton_inmueble", "Quito")),
                new InmuebleCanonico.Fuente(
                    "ESCRITURA_NOTARIAL", "es1", Map.of("canton_inmueble", "  QUITO "))));

    assertEquals("Quito", resultado.campos().get("canton_inmueble").valor());
    assertTrue(resultado.observaciones().isEmpty());
  }

  @Test
  void documentoQueNoAportaInmuebleSeIgnora() {
    var resultado =
        InmuebleCanonico.resolver(
            List.of(
                new InmuebleCanonico.Fuente("CEDULA", "c1", Map.of("lindero_norte", "X")),
                new InmuebleCanonico.Fuente(null, "n1", Map.of("lindero_sur", "Y"))));

    assertFalse(resultado.campos().containsKey("lindero_norte"));
    assertFalse(resultado.campos().containsKey("lindero_sur"));
  }

  @Test
  void datosNulosNoRompen() {
    var resultado =
        InmuebleCanonico.resolver(
            List.of(new InmuebleCanonico.Fuente("AVALUO", "av1", null)));

    assertTrue(resultado.campos().isEmpty());
  }
}
