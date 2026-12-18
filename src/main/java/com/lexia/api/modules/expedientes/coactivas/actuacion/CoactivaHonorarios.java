package com.lexia.api.modules.expedientes.coactivas.actuacion;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Regla de honorarios de coactiva: 15 % sobre el abono cobrado (subtotal), más 15 % de IVA sobre el subtotal.
 * Ejemplo (providencia 068-2020-00160): abono 397,85 → subtotal 59,68 + IVA 8,95 = total 68,63.
 */
record CoactivaHonorarios(BigDecimal subtotal, BigDecimal iva, BigDecimal total) {

  static final BigDecimal TASA = new BigDecimal("0.15");

  static CoactivaHonorarios desdeAbono(BigDecimal abono) {
    BigDecimal subtotal = abono.multiply(TASA).setScale(2, RoundingMode.HALF_UP);
    BigDecimal iva = subtotal.multiply(TASA).setScale(2, RoundingMode.HALF_UP);
    return new CoactivaHonorarios(subtotal, iva, subtotal.add(iva));
  }
}
