package com.lexia.api.modules.notary.municipal;

import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.identity.AuthorizationService;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/notaria/portal-municipal")
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class MunicipalPortalController {

  private final MunicipalPortalConfigRepository configs;
  private final MunicipalPortalCredentialService credentials;
  private final MunicipalTicketSweepService sweep;
  private final MunicipalTicketTrackRepository tracks;
  private final MunicipalTicketStorage storage;
  private final AuthorizationService authorization;
  private final MunicipalPortalProbeService probe;

  public MunicipalPortalController(
      MunicipalPortalConfigRepository configs,
      MunicipalPortalCredentialService credentials,
      MunicipalTicketSweepService sweep,
      MunicipalTicketTrackRepository tracks,
      MunicipalTicketStorage storage,
      AuthorizationService authorization,
      MunicipalPortalProbeService probe) {
    this.configs = configs;
    this.credentials = credentials;
    this.sweep = sweep;
    this.tracks = tracks;
    this.storage = storage;
    this.authorization = authorization;
    this.probe = probe;
  }

  @GetMapping("/gye/dashboard")
  public MunicipalPortalDtos.DashboardDto dashboard() {
    authorization.requirePermission("notaria:portal-municipal:leer");
    UUID tenantId = AuthContext.require().tenantId();
    MunicipalPortalConfig config =
        configs
            .findById(MunicipalPortalCode.GUAYAQUIL_ALCABALA)
            .orElseThrow();
    MunicipalPortalDtos.PortalInfoDto portal =
        new MunicipalPortalDtos.PortalInfoDto(
            config.getCode(), config.getDisplayName(), config.getAppBaseUrl(), config.isActive());
    return new MunicipalPortalDtos.DashboardDto(
        portal,
        credentials.status(tenantId),
        sweep.listTracks(tenantId),
        sweep.getLastSweepAt());
  }

  @PutMapping("/gye/credenciales")
  public MunicipalPortalDtos.CredentialStatusDto guardarCredenciales(
      @RequestBody MunicipalPortalDtos.SaveCredentialBody body) {
    UUID tenantId = AuthContext.require().tenantId();
    return credentials.save(tenantId, body);
  }

  @PostMapping("/gye/barrido")
  public MunicipalPortalDtos.SweepResultDto barridoManual() {
    authorization.requirePermission("notaria:portal-municipal:configurar");
    UUID tenantId = AuthContext.require().tenantId();
    return sweep.sweepNotary(tenantId);
  }

  /** Prueba de humo: login + filtro por codigo catastral (sin remision LEXIA). */
  @PostMapping("/gye/probar-catastral")
  public MunicipalPortalDtos.ProbarCatastralResultDto probarCatastral(
      @RequestBody MunicipalPortalDtos.ProbarCatastralBody body) {
    authorization.requirePermission("notaria:portal-municipal:configurar");
    UUID tenantId = AuthContext.require().tenantId();
    String codigo = body == null ? "" : body.codigoCatastral();
    return probe.probarCatastral(tenantId, codigo);
  }

  @GetMapping("/gye/tracks/{trackId}/ticket")
  public ResponseEntity<byte[]> descargarTicket(@PathVariable UUID trackId) {
    authorization.requirePermission("notaria:portal-municipal:leer");
    UUID tenantId = AuthContext.require().tenantId();
    MunicipalTicketTrack track =
        tracks
            .findById(trackId)
            .filter(t -> tenantId.equals(t.getNotaryTenantId()))
            .orElseThrow();
    String key = track.getTicketStorageKey();
    if (key == null || key.isBlank()) {
      return ResponseEntity.notFound().build();
    }
    byte[] pdf = storage.leer(key);
    String name = track.getTicketFileName() == null ? "ticket.pdf" : track.getTicketFileName();
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "\"")
        .contentType(MediaType.APPLICATION_PDF)
        .body(pdf);
  }
}