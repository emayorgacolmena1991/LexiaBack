package com.lexia.api.modules.expedientes.coactivas.honorarios;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public final class CoactivaAbonoDtos {

  private CoactivaAbonoDtos() {}

  public record AbonoRequest(
      @NotNull @DecimalMin("0.01") @Digits(integer = 10, fraction = 2) BigDecimal monto,
      @NotNull LocalDate fecha,
      @NotBlank @Size(max = 80) String comprobante) {}

  /**
   * {@code emitido}: su providencia ya se emitió y los honorarios quedaron fijos. {@code emitidoCon}
   * son los abonos de esa providencia, incluido este; vacío si está pendiente.
   */
  public record AbonoItem(
      UUID id,
      BigDecimal monto,
      LocalDate fecha,
      String comprobante,
      BigDecimal tasaHonorarios,
      BigDecimal tasaIva,
      BigDecimal honorariosBase,
      BigDecimal honorariosIva,
      BigDecimal honorariosTotal,
      boolean emitido,
      List<UUID> emitidoCon) {}

  /** Comprobante adjunto a un abono. */
  public record AnexoItem(
      UUID id, UUID archivoId, String nombre, long tamanoBytes, int orden, java.time.Instant creadoAt) {}

  /** Abonos del expediente y su suma (monto retenido). */
  public record AbonosResponse(BigDecimal montoRetenido, List<AbonoItem> abonos) {}
}
