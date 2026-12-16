package com.lexia.api.modules.expedientes.escrituracion.masivo;

import com.fasterxml.jackson.annotation.JsonAlias;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public final class IngestaMasivaDtos {

  private IngestaMasivaDtos() {}

  public record CrearLoteRequest(@NotEmpty @Valid List<FilaRequest> filas) {}

  public record FilaRequest(
      @NotBlank @Size(max = 80) String clientRowId,
      @Size(max = 80) String codigo,
      @NotBlank @Size(max = 64) String productCode,
      @NotBlank @Size(max = 64) String canton,
      @Size(max = 32) String ingestionMode) {}

  public record AsignacionesPayload(@NotEmpty @Valid List<AsignacionArchivo> archivos) {}

  public record AsignacionArchivo(
      @NotBlank @Size(max = 80) String clientRowId,
      @NotBlank @Size(max = 40) String borradorId,
      @Size(max = 64) String tipoDocumento,
      @Size(max = 120) String descripcion) {

    public AsignacionArchivo(String clientRowId, String borradorId, String tipoDocumento) {
      this(clientRowId, borradorId, tipoDocumento, null);
    }
  }

  public record ArchivoStatus(
      String fileId,
      String nombre,
      String tipoDocumento,
      String semaforo,
      int confianza,
      boolean legible,
      String mensaje,
      String textoParcial) {}

  public record FilaStatus(
      String clientRowId,
      UUID borradorId,
      UUID expedienteId,
      String codigo,
      String productCode,
      String canton,
      String ingestionMode,
      String ocrEstado,
      String semaforo,
      int confianza,
      String observaciones,
      String iaEstado,
      String iaResumen,
      String estudio,
      List<ArchivoStatus> archivos,
      long procesoInicioMs,
      long ocrDuracionMs,
      long iaInicioMs,
      long procesoDuracionMs,
      String iaErrorCodigo,
      String iaMensajeUsuario,
      List<String> faltantesRequisitos) {}

  public record ResumenLote(
      UUID batchId,
      int totalItems,
      int completados,
      int enProceso,
      int fallidos,
      long tiempoEstimadoRestanteSegundos,
      LoteStatus lote) {}

  public record LoteListItemDto(
      UUID id,
      OffsetDateTime fecha,
      String producto,
      String canton,
      int totalExpedientes,
      int verdes,
      int naranjas,
      int rojos,
      String statusRevision,
      String estado,
      int completados,
      int enProceso) {}

  public record LotesPageDto(List<LoteListItemDto> items, long total, int page, int size) {}

  public record LoteStatus(
      UUID batchId,
      String fase,
      int total,
      int listasOcr,
      int verdes,
      int naranjas,
      int rojos,
      boolean cotejoHabilitado,
      List<FilaStatus> filas,
      int encolados,
      int iaEncolados,
      /** Estudio IA por color (APPROVED, WITH_OBSERVATIONS, REJECTED, sin análisis); no es OCR. */
      int estudioVerdes,
      int estudioNaranjas,
      int estudioRojos,
      int estudioGrises) {}

  public record ExpedienteEnLoteDto(
      String expedienteId,
      String itemId,
      String codigoExpediente,
      String clienteNombre,
      String clienteIdentificacion,
      String producto,
      String canton,
      int totalArchivos,
      int archivosLegibles,
      String semaforo,
      String observacion,
      String estado,
      String iaEstado,
      OffsetDateTime ultimaActualizacion) {}

  public record OverrideRequest(@JsonAlias("justificacion") String motivo) {}

  public record ConfirmarLoteRequest(String confirmadoPor) {}

  public record ReclasificacionLoteFila(
      String clientRowId, UUID expedienteId, int procesados, int omitidos) {}

  /** Reclasificación IA de tipos documentales en todos los expedientes del lote. */
  public record ReclasificacionLoteResponse(
      UUID batchId,
      int expedientes,
      int documentosProcesados,
      int documentosOmitidos,
      int validacionesActualizadas,
      List<ReclasificacionLoteFila> filas) {}
}
