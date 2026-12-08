package com.lexia.api.modules.expedientes.coactivas.oficios;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** Entrada y salida de las rutas de oficios. La cédula del coactivado no sale de la BD. */
public final class CoactivaOficioDtos {

  private CoactivaOficioDtos() {}

  public record JuicioItem(UUID expedienteId, String juicio, String oficinaCodigo, String estado, String motivo) {}

  public record LineaItem(
      UUID id,
      int orden,
      BigDecimal monto,
      String entidadFinanciera,
      String oficioBanco,
      String cuentas,
      String nroTramite,
      LocalDate fechaEnvio,
      Boolean transferido,
      String gestion) {}

  public record OficioItem(
      UUID id,
      String tipo,
      Integer anio,
      Integer secuencial,
      String numero,
      String origen,
      String pestana,
      String sucursal,
      String oficinaCodigo,
      String provincia,
      String objetivo,
      String entidadDestino,
      String proceso,
      LocalDate fechaProvidencia,
      String parte,
      String coactivado,
      LocalDate fechaOficio,
      LocalDate fechaEnvio,
      String nroTramite,
      String respuestaNumero,
      LocalDate respuestaFecha,
      boolean revision,
      List<String> motivos,
      boolean editadoEnLexia,
      Instant actualizadoAt,
      List<JuicioItem> juicios,
      List<LineaItem> lineas) {}

  /** Edición rápida: se envían los cuatro campos (null borra). */
  public record EditarOficio(String nroTramite, LocalDate fechaEnvio, String respuestaNumero, LocalDate respuestaFecha) {}

  public record VincularJuicios(List<UUID> expedienteIds) {}

  public record Siguiente(String tipo, int anio, int secuencial, String numero) {}

  /** Oficio de medidas: se agrupa en uno existente (agregarAOficioId) o se crea uno nuevo. */
  public record DesdeMedidas(
      String tipo,
      LocalDate fechaProvidencia,
      String oficinaCodigo,
      List<UUID> expedienteIds,
      UUID agregarAOficioId,
      String entidadDestino) {}

  public record CrearOficio(
      String tipo,
      Integer anio,
      String oficinaCodigo,
      String objetivo,
      String entidadDestino,
      LocalDate fechaProvidencia,
      LocalDate fechaOficio,
      List<UUID> expedienteIds) {}
}
