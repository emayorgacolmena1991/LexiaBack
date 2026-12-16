package com.lexia.api.modules.notary.municipal;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class MunicipalPortalDtos {

  private MunicipalPortalDtos() {}

  public record PortalInfoDto(
      String code,
      String displayName,
      String appBaseUrl,
      boolean active) {}

  public record CredentialStatusDto(
      boolean configured,
      String logonIdentifierMasked,
      Instant configuredAt,
      Instant lastLoginAt,
      Boolean lastLoginOk,
      String lastLoginError) {}

  public record SaveCredentialBody(String logonIdentifier, String password) {}

  public record TicketTrackDto(
      UUID id,
      UUID remisionId,
      UUID firmLegalCaseId,
      String codigoCatastral,
      String estado,
      String portalEstado,
      String portalSolicitud,
      Instant nextCheckAt,
      Instant ticketReadyAt,
      Instant notifiedAt,
      String lastError) {}

  public record SweepResultDto(int tracksSynced, int tracksProcessed, int ticketsDownloaded) {}

  public record DashboardDto(
      PortalInfoDto portal,
      CredentialStatusDto credential,
      List<TicketTrackDto> tracksPendientes,
      Instant lastSweepAt) {}

  public record ProbarCatastralBody(String codigoCatastral) {}

  public record PortalRowDto(
      String tramite,
      String solicitud,
      String tipo,
      String estado,
      boolean verTicketDisponible) {}

  public record ProbarCatastralResultDto(
      String codigoCatastral,
      boolean loginOk,
      List<PortalRowDto> filas,
      String error) {}
}