package com.lexia.api.modules.expedientes.coactivas.actuacion;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class CoactivaHonorariosTest {

  @Test
  void abonoDeProvidencia068_2020_00160() {
    CoactivaHonorarios h = CoactivaHonorarios.desdeAbono(new BigDecimal("397.85"));

    assertEquals(new BigDecimal("59.68"), h.subtotal());
    assertEquals(new BigDecimal("8.95"), h.iva());
    assertEquals(new BigDecimal("68.63"), h.total());
  }
}
