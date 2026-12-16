package com.lexia.api.modules.notary.municipal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(schema = "control", name = "municipal_ticket_track")
public class MunicipalTicketTrack {

  @Id private UUID id;

  @Column(name = "remision_id", nullable = false, unique = true)
  private UUID remisionId;

  @Column(name = "firm_tenant_id", nullable = false)
  private UUID firmTenantId;

  @Column(name = "notary_tenant_id", nullable = false)
  private UUID notaryTenantId;

  @Column(name = "firm_legal_case_id", nullable = false)
  private UUID firmLegalCaseId;

  @Column(name = "emitido_por_user_id")
  private UUID emitidoPorUserId;

  @Column(name = "portal_code", nullable = false, length = 64)
  private String portalCode;

  @Column(name = "codigo_catastral", length = 80)
  private String codigoCatastral;

  @Column(name = "estado", nullable = false, length = 40)
  private String estado;

  @Column(name = "portal_solicitud", length = 40)
  private String portalSolicitud;

  @Column(name = "portal_tramite", length = 40)
  private String portalTramite;

  @Column(name = "portal_estado", length = 80)
  private String portalEstado;

  @Column(name = "ticket_storage_key", length = 512)
  private String ticketStorageKey;

  @Column(name = "ticket_file_name", length = 255)
  private String ticketFileName;

  @Column(name = "firm_legal_document_id")
  private UUID firmLegalDocumentId;

  @Column(name = "next_check_at", nullable = false)
  private Instant nextCheckAt;

  @Column(name = "check_count", nullable = false)
  private int checkCount;

  @Column(name = "ticket_ready_at")
  private Instant ticketReadyAt;

  @Column(name = "notified_at")
  private Instant notifiedAt;

  @Column(name = "last_error", columnDefinition = "text")
  private String lastError;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected MunicipalTicketTrack() {}

  public static MunicipalTicketTrack fromRemision(
      UUID remisionId,
      UUID firmTenantId,
      UUID notaryTenantId,
      UUID firmLegalCaseId,
      UUID emitidoPorUserId,
      String portalCode,
      Instant emitidoEn,
      Instant now,
      Instant firstCheck) {
    MunicipalTicketTrack t = new MunicipalTicketTrack();
    t.id = UUID.randomUUID();
    t.remisionId = remisionId;
    t.firmTenantId = firmTenantId;
    t.notaryTenantId = notaryTenantId;
    t.firmLegalCaseId = firmLegalCaseId;
    t.emitidoPorUserId = emitidoPorUserId;
    t.portalCode = portalCode;
    t.estado = MunicipalTicketTrackEstado.PENDIENTE.name();
    t.nextCheckAt = firstCheck;
    t.checkCount = 0;
    t.createdAt = now;
    t.updatedAt = now;
    return t;
  }

  public UUID getId() {
    return id;
  }

  public UUID getRemisionId() {
    return remisionId;
  }

  public UUID getFirmTenantId() {
    return firmTenantId;
  }

  public UUID getNotaryTenantId() {
    return notaryTenantId;
  }

  public UUID getFirmLegalCaseId() {
    return firmLegalCaseId;
  }

  public UUID getEmitidoPorUserId() {
    return emitidoPorUserId;
  }

  public String getPortalCode() {
    return portalCode;
  }

  public String getCodigoCatastral() {
    return codigoCatastral;
  }

  public void setCodigoCatastral(String codigoCatastral) {
    this.codigoCatastral = codigoCatastral;
  }

  public MunicipalTicketTrackEstado estadoEnum() {
    return MunicipalTicketTrackEstado.fromDb(estado);
  }

  public String getEstado() {
    return estado;
  }

  public void setEstado(MunicipalTicketTrackEstado estado) {
    this.estado = estado.name();
  }

  public String getPortalSolicitud() {
    return portalSolicitud;
  }

  public void setPortalSolicitud(String portalSolicitud) {
    this.portalSolicitud = portalSolicitud;
  }

  public String getPortalTramite() {
    return portalTramite;
  }

  public void setPortalTramite(String portalTramite) {
    this.portalTramite = portalTramite;
  }

  public String getPortalEstado() {
    return portalEstado;
  }

  public void setPortalEstado(String portalEstado) {
    this.portalEstado = portalEstado;
  }

  public String getTicketStorageKey() {
    return ticketStorageKey;
  }

  public void attachTicket(String storageKey, String fileName, Instant readyAt, Instant now) {
    this.ticketStorageKey = storageKey;
    this.ticketFileName = fileName;
    this.ticketReadyAt = readyAt;
    this.estado = MunicipalTicketTrackEstado.ADJUNTO.name();
    this.updatedAt = now;
  }

  public String getTicketFileName() {
    return ticketFileName;
  }

  public UUID getFirmLegalDocumentId() {
    return firmLegalDocumentId;
  }

  public void setFirmLegalDocumentId(UUID firmLegalDocumentId) {
    this.firmLegalDocumentId = firmLegalDocumentId;
  }

  public Instant getNextCheckAt() {
    return nextCheckAt;
  }

  public void deferCheck(Instant next, Instant now) {
    this.nextCheckAt = next;
    this.updatedAt = now;
  }

  public void bumpCheck(Instant next, Instant now) {
    this.checkCount++;
    this.nextCheckAt = next;
    this.updatedAt = now;
  }

  public int getCheckCount() {
    return checkCount;
  }

  public Instant getTicketReadyAt() {
    return ticketReadyAt;
  }

  public Instant getNotifiedAt() {
    return notifiedAt;
  }

  public void markNotified(Instant now) {
    this.notifiedAt = now;
    this.estado = MunicipalTicketTrackEstado.NOTIFICADO.name();
    this.updatedAt = now;
  }

  public String getLastError() {
    return lastError;
  }

  public void setError(String message, MunicipalTicketTrackEstado estado, Instant next, Instant now) {
    this.lastError = message;
    this.estado = estado.name();
    this.nextCheckAt = next;
    this.updatedAt = now;
  }
}