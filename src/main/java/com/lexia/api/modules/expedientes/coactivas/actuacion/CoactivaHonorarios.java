package com.lexia.api.modules.expedientes.coactivas.actuacion;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Honorarios de coactiva: un porcentaje sobre el abono cobrado (subtotal) y un IVA sobre ese subtotal.
 * Las tasas vienen de la vigencia guardada; sin vigencia, 15 % y 15 %.
 * Ejemplo (providencia 068-2020-00160): abono 397,85 → subtotal 59,68 + IVA 8,95 = total 68,63.
 */
public record CoactivaHonorarios(BigDecimal subtotal, BigDecimal iva, BigDecimal total) {

  static final BigDecimal PORCENTAJE_POR_DEFECTO = new BigDecimal("15");

  public static CoactivaHonorarios desdeAbono(BigDecimal abono) {
    return desdeAbono(abono, PORCENTAJE_POR_DEFECTO, PORCENTAJE_POR_DEFECTO);
  }

  /** Tasas en porcentaje, por ejemplo 15 para 15 %. */
  public static CoactivaHonorarios desdeAbono(
      BigDecimal abono, BigDecimal porcentajeHonorarios, BigDecimal porcentajeIva) {
    BigDecimal subtotal =
        abono.multiply(porcentajeHonorarios.movePointLeft(2)).setScale(2, RoundingMode.HALF_UP);
    BigDecimal iva = subtotal.multiply(porcentajeIva.movePointLeft(2)).setScale(2, RoundingMode.HALF_UP);
    return new CoactivaHonorarios(subtotal, iva, subtotal.add(iva));
  }
}
