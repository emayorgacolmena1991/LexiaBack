package com.lexia.api.modules.expedientes.coactivas.actuacion;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CoactivaPlantillaVisibleTest {

  @Test
  void conAbonosSeOcultanLosFormatosDeEmbargoYSeMuestranLosDeAbono() {
    assertFalse(CoactivaActuacionService.plantillaVisible("honorarios-providencia", true));
    assertFalse(CoactivaActuacionService.plantillaVisible("honorarios-informe", true));
    assertTrue(CoactivaActuacionService.plantillaVisible("honorarios-abono-providencia", true));
    assertTrue(CoactivaActuacionService.plantillaVisible("honorarios-abono-informe", true));
  }

  @Test
  void sinAbonosSeOcultanLosFormatosDeAbonoYSeMuestranLosDeEmbargo() {
    assertTrue(CoactivaActuacionService.plantillaVisible("honorarios-providencia", false));
    assertTrue(CoactivaActuacionService.plantillaVisible("honorarios-informe", false));
    assertFalse(CoactivaActuacionService.plantillaVisible("honorarios-abono-providencia", false));
    assertFalse(CoactivaActuacionService.plantillaVisible("honorarios-abono-informe", false));
  }

  @Test
  void otrasPlantillasSiempreSeMuestran() {
    assertTrue(CoactivaActuacionService.plantillaVisible("honorarios-solicitud", true));
    assertTrue(CoactivaActuacionService.plantillaVisible("honorarios-solicitud", false));
  }
}
