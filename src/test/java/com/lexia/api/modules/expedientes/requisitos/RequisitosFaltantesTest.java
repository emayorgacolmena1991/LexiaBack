package com.lexia.api.modules.expedientes.requisitos;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService.Resolucion;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Faltantes por requisito: único cálculo compartido por la alerta del masivo y el cotejo IA. */
class RequisitosFaltantesTest {

  private static RequisitoAplicable req(String tipo, boolean obligatorio) {
    return new RequisitoAplicable(tipo, tipo, obligatorio, false, false, null, null, "ALL", 0, 0);
  }

  @Test
  void soloObligatoriosSinDocumentoDeSuTipo() {
    Resolucion r =
        new Resolucion(
            "VIV_TERMINADA_IND",
            "GUAYAQUIL",
            false,
            List.of(),
            List.of(
                req("CEDULA", true),
                req("PREDIAL", true),
                req("ROL_PAGOS", false),
                req("AVALUO", true),
                req("AVALUO", true)),
            List.of());

    List<RequisitoAplicable> faltan = r.obligatoriosSinDocumento(List.of("CEDULA"));

    assertEquals(List.of("PREDIAL", "AVALUO"), faltan.stream().map(RequisitoAplicable::tipo).toList());
  }

  @Test
  void sinPresentesFaltanTodosLosObligatorios() {
    Resolucion r =
        new Resolucion(
            "VIV_TERMINADA_IND", "GUAYAQUIL", false, List.of(),
            List.of(req("CEDULA", true), req("ROL_PAGOS", false)), List.of());

    assertEquals(1, r.obligatoriosSinDocumento(null).size());
  }
}
