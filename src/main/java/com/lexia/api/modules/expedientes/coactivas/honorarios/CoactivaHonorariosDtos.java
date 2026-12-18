package com.lexia.api.modules.expedientes.coactivas.honorarios;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;

public final class CoactivaHonorariosDtos {

  private CoactivaHonorariosDtos() {}

  /**
   * Tasas vigentes hoy. {@code porDefecto} es true cuando no hay vigencia guardada y se usa el 15 %.
   */
  public record HonorariosItem(
      BigDecimal tasaHonorarios,
      BigDecimal tasaIva,
      LocalDate vigenteDesde,
      boolean porDefecto) {}

  public record HonorariosRequest(
      @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal tasaHonorarios,
      @NotNull @DecimalMin("0") @DecimalMax("100") BigDecimal tasaIva) {}
}
