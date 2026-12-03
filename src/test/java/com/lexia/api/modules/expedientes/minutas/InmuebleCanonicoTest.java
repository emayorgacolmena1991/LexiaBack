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
  void historiaDeDominioGanaAlAvaluoYRegistraDiscrepanciaSobreElAvaluo() {
    var resultado =
        InmuebleCanonico.resolver(
            List.of(
                new InmuebleCanonico.Fuente("AVALUO", "av1", Map.of("lindero_norte", "Calle B")),
                new InmuebleCanonico.Fuente(
                    "HISTORIA_DOMINIO", "hd1", Map.of("lindero_norte", "Calle A"))));

    assertEquals("Calle A", resultado.campos().get("lindero_norte").valor());
    assertEquals("hd1", resultado.campos().get("lindero_norte").fuenteDocumentoId());
    assertEquals(1, resultado.discrepancias().size());
    assertEquals("lindero_norte", resultado.discrepancias().get(0).campo());
    assertEquals("av1", resultado.discrepancias().get(0).documentoId());
  }

  @Test
  void consolidadoDelLlmGanaYLosDocumentosSoloComparan() {
    var consolidado =
        Map.of(
            "canton_inmueble",
            new InmuebleCanonico.Valor("Guayaquil", "hd1"));
    var resultado =
        InmuebleCanonico.resolver(
            consolidado,
            List.of(
                new InmuebleCanonico.Fuente(
                    "AVALUO (Certificado de Avalúo de Predio Urbano)",
                    "av1",
                    Map.of("canton", "Durán"))));

    assertEquals("Guayaquil", resultado.campos().get("canton_inmueble").valor());
    assertEquals("hd1", resultado.campos().get("canton_inmueble").fuenteDocumentoId());
    assertEquals(1, resultado.discrepancias().size());
    assertEquals("av1", resultado.discrepancias().get(0).documentoId());
  }

  @Test
  void tipoConSufijoSeReconoceComoAvaluo() {
    assertEquals(2, InmuebleCanonico.prioridad("AVALUO (Certificado de Avalúo de Predio Urbano)"));
    assertEquals(0, InmuebleCanonico.prioridad("HISTORIA_DOMINIO"));
    assertEquals(-1, InmuebleCanonico.prioridad("MINUTA DE CANCELACION DE HIPOTECA (OTRO)"));
  }

  /** Claves reales de un expediente de prueba (linderos en un solo texto, areaSolar/areaTotal). */
  @Test
  void claveRealesDeOcrDeAResuelvenLinderosYSuperficie() {
    var resultado =
        InmuebleCanonico.resolver(
            List.of(
                new InmuebleCanonico.Fuente(
                    "AVALUO (Certificado de Avalúo de Predio Urbano)",
                    "fd21",
                    Map.of("areaConstruccion", "79.76 m2", "areaSolar", "120 m2")),
                new InmuebleCanonico.Fuente(
                    "HISTORIA_DOMINIO",
                    "3d3e",
                    Map.of("areaTotal", "120.00 m2")),
                new InmuebleCanonico.Fuente(
                    "ESCRITURA_ANTECEDENTE",
                    "5bb6",
                    Map.of(
                        "areaConstruccion",
                        "79.76 m2",
                        "linderos",
                        "NORTE: Solar 19 con 15,00 m; SUR: Solar 21 con 15,00 m; "
                            + "ESTE: Vía pública con 8,00 m; OESTE: Solar 3 con 8,00 m."))));

    assertEquals("Solar 19 con 15,00 m", resultado.campos().get("lindero_norte").valor());
    assertEquals("5bb6", resultado.campos().get("lindero_norte").fuenteDocumentoId());
    assertEquals("Solar 21 con 15,00 m", resultado.campos().get("lindero_sur").valor());
    assertEquals("Vía pública con 8,00 m", resultado.campos().get("lindero_este").valor());
    assertEquals("Solar 3 con 8,00 m.", resultado.campos().get("lindero_oeste").valor());
    // La historia de dominio gana («120.00 m2»); el avalúo da 120 y es el mismo número.
    assertEquals("120.00 m2", resultado.campos().get("superficie_m2").valor());
    assertEquals("3d3e", resultado.campos().get("superficie_m2").fuenteDocumentoId());
    assertTrue(resultado.discrepancias().stream().noneMatch(d -> d.campo().equals("superficie_m2")));
  }

  @Test
  void sinDatoEnLaPrioridadAlta_usaElSiguienteConSuFuente() {
    var resultado =
        InmuebleCanonico.resolver(
            List.of(
                new InmuebleCanonico.Fuente("HISTORIA_DOMINIO", "hd1", Map.of("lindero_norte", " ")),
                new InmuebleCanonico.Fuente("AVALUO", "av1", Map.of("superficie_m2", "120.50"))));

    assertNull(resultado.campos().get("lindero_norte"));
    assertEquals("120.50", resultado.campos().get("superficie_m2").valor());
    assertEquals("av1", resultado.campos().get("superficie_m2").fuenteDocumentoId());
    assertTrue(resultado.discrepancias().isEmpty());
  }

  @Test
  void mismoValorConOtraCapitalizacionNoGeneraDiscrepancia() {
    var resultado =
        InmuebleCanonico.resolver(
            List.of(
                new InmuebleCanonico.Fuente(
                    "HISTORIA_DOMINIO", "hd1", Map.of("canton_inmueble", "Quito")),
                new InmuebleCanonico.Fuente(
                    "ESCRITURA_NOTARIAL", "es1", Map.of("canton_inmueble", "  QUITO "))));

    assertEquals("Quito", resultado.campos().get("canton_inmueble").valor());
    assertTrue(resultado.discrepancias().isEmpty());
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
        InmuebleCanonico.resolver(List.of(new InmuebleCanonico.Fuente("AVALUO", "av1", null)));

    assertTrue(resultado.campos().isEmpty());
  }
}
