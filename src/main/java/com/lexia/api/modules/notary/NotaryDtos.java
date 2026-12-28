package com.lexia.api.modules.notary;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class NotaryDtos {

  private NotaryDtos() {}

  public record NotaryCatalogItemDto(
      UUID notaryTenantId,
      String tenantCode,
      String officialName,
      String canton,
      String ruc,
      String notaryNumber,
      String notaryHolderName,
      String contactEmail,
      boolean assigned,
      String partnershipStatus) {}

  public record PartnershipDto(
      UUID id,
      UUID firmTenantId,
      UUID notaryTenantId,
      String status,
      Instant approvedAt,
      String notaryOfficialName,
      String firmTenantName) {}

  public record RemisionDocumentContent(String fileName, String mimeType, byte[] bytes) {}

  public record RequestPartnershipBody(String notaryTenantCode, String notaryRuc) {}

  public record InvitarBufeteBody(String firmRuc, String firmTenantCode) {}

  public record SetAssignmentBody(boolean active) {}

  public record CreateRemisionBody(
      UUID notaryTenantId,
      UUID legalCaseId,
      String observacionesBufete) {}

  public record RemisionDocumentDto(
      UUID id,
      String displayName,
      Long sizeBytes,
      String statusLabel,
      int sortOrder,
      /** {@code doc_type} del snapshot (p. ej. SOPORTE_INGRESOS); null sin tipo. */
      String tipoDocumento) {}

  /** Envío del bufete a una notaría: sin datos de la notaría más allá de su nombre. */
  public record EnvioBufeteDto(
      UUID id,
      String expedienteCodigo,
      UUID legalCaseId,
      String notariaNombre,
      String estado,
      int versionVigente,
      Instant emitidoEn) {}

  public record EnviosBufetePage(List<EnvioBufeteDto> items, int page, int size, long total) {}

  public record RemisionDto(
      UUID id,
      UUID firmTenantId,
      UUID notaryTenantId,
      UUID firmLegalCaseId,
      String expedienteCodigo,
      String asunto,
      String estado,
      int pasoNotarial,
      String actaLabel,
      int documentosCount,
      int versionActual,
      String notariaNombre,
      Instant emitidoEn,
      Instant recibidoEn,
      Instant actualizadoEn,
      String observacionesBufete,
      String observacionesNotaria,
      List<RemisionDocumentDto> documentos,
      /** Hay alertas de tarifa o impuestos en la versión vigente (ícono de la bandeja). */
      boolean alertasTarifaImpuestos) {}

  public record AlertaPersonaDto(String rol, String nombre) {}

  /**
   * Campo de la solicitud de exoneración. {@code tipo}: TEXTO, SI_NO, CHECK u OPCION ({@code
   * opciones}). {@code valor} es el prellenado ("" si no hay); solo los {@code editable} los llena
   * la notaría.
   */
  public record CampoExoneracionDto(
      String clave,
      String seccion,
      String etiqueta,
      String tipo,
      List<String> opciones,
      String valor,
      boolean editable) {}

  /** Valores que la notaría llenó en el panel; solo claves editables. */
  public record ExoneracionBody(Map<String, String> valores) {}

  /** {@code formularioExoneracion}: hay solicitud municipal prellenada para descargar. */
  public record AlertaDto(
      String codigo,
      String nivel,
      String titulo,
      String detalle,
      List<AlertaPersonaDto> personas,
      boolean formularioExoneracion) {}

  public record CrearVersionBody(String observacionesBufete) {}

  public record RemisionVersionDto(
      int versionNo,
      Instant createdAt,
      String createdBy,
      String observacionesBufete,
      String minutaFileName,
      String contratoFileName,
      long cantidadDocumentos) {}

  public record RemisionVersionDetalleDto(
      int versionNo,
      Instant createdAt,
      String createdBy,
      String observacionesBufete,
      String minutaFileName,
      String contratoFileName,
      List<RemisionDocumentDto> documentos) {}

  public record AdvanceRemisionBody(String observacionesNotaria) {}

  public record DevolverRemisionBody(String observacionesNotaria) {}

  public record CampoFormularioDto(String clave, String etiqueta, String valor, String origen) {}

  public record EscrituraFormularioDto(int versionNo, List<CampoFormularioDto> campos) {}

  public record GenerarEscrituraBody(java.util.Map<String, String> valores) {}

  public record EscrituraDto(
      UUID id,
      int versionNo,
      String fileName,
      Instant generatedAt,
      String generatedBy,
      List<String> camposVacios,
      java.util.Map<String, String> valores,
      /** La notaría la compartió con el bufete (inmutable). */
      boolean compartida,
      /** Etiquetas de los datos que no se pudieron pasar a letras; solo en la respuesta de generar. */
      List<String> camposSinConvertir) {}

  /** Escritura que la notaría compartió con el bufete: lo que el bufete necesita para elegirla. */
  public record EscrituraCompartidaDto(
      UUID id, int versionNo, String fileName, Instant compartidaEn, int camposVacios) {}
}
