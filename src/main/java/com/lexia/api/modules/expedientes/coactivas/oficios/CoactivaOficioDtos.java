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
      List<LineaItem> lineas,
      Integer fojaInicio,
      Integer fojaFin) {}

  /** Edición rápida: se envían los cuatro campos (null borra). */
  public record EditarOficio(String nroTramite, LocalDate fechaEnvio, String respuestaNumero, LocalDate respuestaFecha) {}

  public record VincularJuicios(List<UUID> expedienteIds) {}

  /** Cédula del coactivado y su origen: PARTICIPANTE o ANALISIS_IA; nulos si no hay. */
  public record CedulaDeudor(String cedula, String fuente) {}

  public record Siguiente(String tipo, int anio, int secuencial, String numero) {}

  /**
   * Registro a mano. Sin numeroManual se reserva el siguiente número (LEXIA); con él se guarda tal cual
   * (MANUAL) y no consume la secuencia.
   */
  public record RegistrarOficio(
      String tipo,
      Integer anio,
      String numeroManual,
      String oficinaCodigo,
      String objetivo,
      String entidadDestino,
      LocalDate fechaProvidencia,
      LocalDate fechaOficio,
      List<UUID> expedienteIds,
      String nroTramite,
      LocalDate fechaEnvio,
      String respuestaNumero,
      LocalDate respuestaFecha) {}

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

  /** Línea de embargo de la ficha completa (todos los campos opcionales). */
  public record LineaNueva(
      BigDecimal monto,
      String entidadFinanciera,
      String oficioBanco,
      String cuentas,
      String nroTramite,
      LocalDate fechaEnvio,
      Boolean transferido,
      String gestion) {}

  /**
   * Alta completa desde la pestaña Oficios del expediente. Solo el tipo es obligatorio; sin numeroManual
   * se reserva el número automático (formato NNNN-AAAA-SIGLAS-TIPO-ENTIDAD), con él se guarda tal cual.
   */
  public record NuevoOficio(
      String tipo,
      Integer anio,
      String numeroManual,
      String oficinaCodigo,
      String objetivo,
      String entidadDestino,
      LocalDate fechaProvidencia,
      LocalDate fechaOficio,
      String proceso,
      String coactivado,
      String provincia,
      String sucursal,
      String nroTramite,
      LocalDate fechaEnvio,
      String respuestaNumero,
      LocalDate respuestaFecha,
      List<LineaNueva> lineas,
      List<UUID> expedienteIds) {}

  /**
   * Edición completa de un oficio ya registrado. El tipo no cambia. {@code numeroManual} vacío conserva el número;
   * {@code lineas} nulo conserva las líneas; si viene, reemplaza las anteriores.
   */
  public record EditarOficioCompleto(
      String numeroManual,
      String oficinaCodigo,
      String objetivo,
      String entidadDestino,
      LocalDate fechaProvidencia,
      LocalDate fechaOficio,
      String proceso,
      String coactivado,
      String provincia,
      String sucursal,
      String nroTramite,
      LocalDate fechaEnvio,
      String respuestaNumero,
      LocalDate respuestaFecha,
      List<LineaNueva> lineas) {}
}
