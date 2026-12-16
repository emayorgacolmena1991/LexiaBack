package com.lexia.api.modules.notary.municipal;

import com.lexia.api.modules.notary.NotaryRemision;
import com.lexia.api.modules.notary.NotaryRemisionEstado;
import com.lexia.api.modules.notary.NotaryRemisionRepository;
import com.lexia.api.modules.notary.municipal.portal.MunicipalPortalClient;
import com.lexia.api.modules.notary.municipal.portal.MunicipalPortalRow;
import com.lexia.api.modules.notary.municipal.portal.MunicipalPortalSession;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class MunicipalTicketSweepService {

  private static final Logger LOG = LoggerFactory.getLogger(MunicipalTicketSweepService.class);

  private static final List<String> REMISION_ESTADOS_ABIERTOS =
      List.of(
          NotaryRemisionEstado.ENVIADO_A_NOTARIA.name(),
          NotaryRemisionEstado.RECIBIDO.name(),
          NotaryRemisionEstado.EN_TRAMITE.name());

  private static final List<String> TRACK_TERMINAL =
      List.of(
          MunicipalTicketTrackEstado.NOTIFICADO.name(),
          MunicipalTicketTrackEstado.SIN_CATASTRO.name(),
          MunicipalTicketTrackEstado.NO_ENCONTRADO.name());

  private final NotaryRemisionRepository remisiones;
  private final MunicipalTicketTrackRepository tracks;
  private final MunicipalPortalConfigRepository configs;
  private final MunicipalPortalCredentialService credentialService;
  private final MunicipalPortalCredentialRepository credentials;
  private final MunicipalCodigoCatastralResolver catastralResolver;
  private final MunicipalPortalClient portal;
  private final MunicipalTicketStorage storage;
  private final MunicipalTicketNotificationService notifications;
  private final MunicipalTicketFirmAttachmentService firmAttachment;
  private final MunicipalPortalProperties properties;

  private volatile Instant lastSweepAt;

  public MunicipalTicketSweepService(
      NotaryRemisionRepository remisiones,
      MunicipalTicketTrackRepository tracks,
      MunicipalPortalConfigRepository configs,
      MunicipalPortalCredentialService credentialService,
      MunicipalPortalCredentialRepository credentials,
      MunicipalCodigoCatastralResolver catastralResolver,
      MunicipalPortalClient portal,
      MunicipalTicketStorage storage,
      MunicipalTicketNotificationService notifications,
      MunicipalTicketFirmAttachmentService firmAttachment,
      MunicipalPortalProperties properties) {
    this.remisiones = remisiones;
    this.tracks = tracks;
    this.configs = configs;
    this.credentialService = credentialService;
    this.credentials = credentials;
    this.catastralResolver = catastralResolver;
    this.portal = portal;
    this.storage = storage;
    this.notifications = notifications;
    this.firmAttachment = firmAttachment;
    this.properties = properties;
  }

  public Instant getLastSweepAt() {
    return lastSweepAt;
  }

  @Transactional
  public MunicipalPortalDtos.SweepResultDto sweepNotary(UUID notaryTenantId) {
    MunicipalPortalConfig config = requireActivePortal();
    int synced = syncTracks(notaryTenantId, config);
    List<MunicipalTicketTrack> due =
        tracks
            .findDueForSweep(notaryTenantId, Instant.now(), TRACK_TERMINAL)
            .stream()
            .limit(Math.max(1, properties.getMaxTracksPerSweep()))
            .toList();
    if (due.isEmpty()) {
      lastSweepAt = Instant.now();
      return new MunicipalPortalDtos.SweepResultDto(synced, 0, 0);
    }
    MunicipalPortalCredential credential;
    try {
      credential = credentialService.requireForWorker(notaryTenantId);
    } catch (IllegalStateException ex) {
      LOG.debug("Barrido omitido: {}", ex.getMessage());
      lastSweepAt = Instant.now();
      return new MunicipalPortalDtos.SweepResultDto(synced, 0, 0);
    }
    String password = credentialService.decryptPassword(credential);
    int processed = 0;
    int downloaded = 0;
    MunicipalPortalSession session = null;
    try {
      session = portal.login(config, credential.getLogonIdentifier(), password);
      credential.recordLogin(Instant.now(), true, null);
      credentials.save(credential);
      for (MunicipalTicketTrack track : due) {
        processed++;
        downloaded += processTrack(session, config, track) ? 1 : 0;
      }
    } catch (RuntimeException ex) {
      LOG.warn("Barrido municipal falló para notaría {}: {}", notaryTenantId, ex.getMessage());
      credential.recordLogin(Instant.now(), false, truncate(ex.getMessage(), 500));
      credentials.save(credential);
      throw ex;
    } finally {
      if (session != null) {
        try {
          portal.logout(session);
        } catch (RuntimeException ex) {
          LOG.debug("logout municipal: {}", ex.getMessage());
        }
      }
    }
    lastSweepAt = Instant.now();
    return new MunicipalPortalDtos.SweepResultDto(synced, processed, downloaded);
  }

  private boolean processTrack(
      MunicipalPortalSession session, MunicipalPortalConfig config, MunicipalTicketTrack track) {
    Instant now = Instant.now();
    Optional<NotaryRemision> remisionOpt = remisiones.findById(track.getRemisionId());
    if (remisionOpt.isEmpty()) {
      track.setError("Remisión no encontrada", MunicipalTicketTrackEstado.ERROR, farFuture(), now);
      tracks.save(track);
      return false;
    }
    NotaryRemision remision = remisionOpt.get();
    Instant emitidoEn = remision.getEmitidoEn();
    Duration minWait = Duration.ofMinutes(properties.getMinWaitAfterSendMinutes());
    if (emitidoEn != null && emitidoEn.plus(minWait).isAfter(now)) {
      track.setEstado(MunicipalTicketTrackEstado.ESPERANDO_VENTANA);
      track.deferCheck(emitidoEn.plus(minWait), now);
      tracks.save(track);
      return false;
    }
    if (track.getCodigoCatastral() == null || track.getCodigoCatastral().isBlank()) {
      Optional<String> codigo =
          catastralResolver.resolve(track.getFirmTenantId(), track.getFirmLegalCaseId());
      if (codigo.isEmpty()) {
        track.setError(
            "Sin código catastral en el expediente",
            MunicipalTicketTrackEstado.SIN_CATASTRO,
            farFuture(),
            now);
        tracks.save(track);
        return false;
      }
      track.setCodigoCatastral(codigo.get());
    }
    if (track.estadoEnum() == MunicipalTicketTrackEstado.ADJUNTO
        || track.estadoEnum() == MunicipalTicketTrackEstado.NOTIFICADO) {
      return false;
    }
    try {
      List<MunicipalPortalRow> rows =
          portal.buscarPorCodigoCatastral(session, config, track.getCodigoCatastral());
      if (rows.isEmpty()) {
        track.bumpCheck(nextRecheck(now), now);
        track.setEstado(MunicipalTicketTrackEstado.PENDIENTE);
        track.setPortalEstado(null);
        tracks.save(track);
        return false;
      }
      MunicipalPortalRow best = pickBest(rows);
      track.setPortalTramite(best.tramite());
      track.setPortalSolicitud(best.solicitud());
      track.setPortalEstado(best.estado());
      if (!best.verTicketDisponible()) {
        track.setEstado(MunicipalTicketTrackEstado.EN_PORTAL_SIN_TICKET);
        track.bumpCheck(nextRecheck(now), now);
        tracks.save(track);
        return false;
      }
      track.setEstado(MunicipalTicketTrackEstado.TICKET_LISTO);
      Optional<byte[]> pdf = portal.descargarTicket(session, config, best);
      if (pdf.isEmpty() || pdf.get().length == 0) {
        track.bumpCheck(nextRecheck(now), now);
        tracks.save(track);
        return false;
      }
      String fileName = "ticket-" + best.solicitud() + ".pdf";
      String key = storage.guardarPdf(track.getNotaryTenantId(), track.getRemisionId(), fileName, pdf.get());
      track.attachTicket(key, fileName, now, now);
      firmAttachment.adjuntarSiFalta(track, fileName, pdf.get());
      tracks.save(track);
      notifications.notificarTicketListo(track, best.solicitud());
      track.markNotified(now);
      tracks.save(track);
      return true;
    } catch (RuntimeException ex) {
      LOG.warn(
          "Track {} catastral {}: {}",
          track.getRemisionId(),
          track.getCodigoCatastral(),
          ex.getMessage());
      track.setError(truncate(ex.getMessage(), 500), MunicipalTicketTrackEstado.ERROR, nextRecheck(now), now);
      tracks.save(track);
      return false;
    }
  }

  private static MunicipalPortalRow pickBest(List<MunicipalPortalRow> rows) {
    for (MunicipalPortalRow row : rows) {
      if (row.verTicketDisponible()) {
        return row;
      }
    }
    return rows.get(0);
  }

  private int syncTracks(UUID notaryTenantId, MunicipalPortalConfig config) {
    List<NotaryRemision> abiertas =
        remisiones.findByNotaryTenantIdAndEstadoInOrderByEmitidoEnDesc(
            notaryTenantId, REMISION_ESTADOS_ABIERTOS);
    Set<UUID> already = new HashSet<>(tracks.listRemisionIdsTracked(notaryTenantId));
    int created = 0;
    Instant now = Instant.now();
    Duration minWait = Duration.ofMinutes(properties.getMinWaitAfterSendMinutes());
    for (NotaryRemision remision : abiertas) {
      if (already.contains(remision.getId())) {
        continue;
      }
      Instant firstCheck =
          remision.getEmitidoEn() == null
              ? now
              : remision.getEmitidoEn().plus(minWait);
      tracks.save(
          MunicipalTicketTrack.fromRemision(
              remision.getId(),
              remision.getFirmTenantId(),
              remision.getNotaryTenantId(),
              remision.getFirmLegalCaseId(),
              remision.getEmitidoPorUserId(),
              config.getCode(),
              remision.getEmitidoEn(),
              now,
              firstCheck));
      created++;
    }
    return created;
  }

  private MunicipalPortalConfig requireActivePortal() {
    return configs
        .findById(MunicipalPortalCode.GUAYAQUIL_ALCABALA)
        .filter(MunicipalPortalConfig::isActive)
        .orElseThrow(() -> new IllegalStateException("Portal municipal inactivo"));
  }

  private Instant nextRecheck(Instant from) {
    return from.plus(Duration.ofMinutes(properties.getRecheckIntervalMinutes()));
  }

  private static Instant farFuture() {
    return Instant.parse("2099-01-01T00:00:00Z");
  }

  private static String truncate(String msg, int max) {
    if (msg == null) {
      return null;
    }
    return msg.length() <= max ? msg : msg.substring(0, max);
  }

  @Transactional(readOnly = true)
  public List<MunicipalPortalDtos.TicketTrackDto> listTracks(UUID notaryTenantId) {
    return tracks.findByNotaryTenantIdOrderByUpdatedAtDesc(notaryTenantId).stream()
        .filter(t -> t.getNotifiedAt() == null)
        .limit(100)
        .map(this::toDto)
        .toList();
  }

  private MunicipalPortalDtos.TicketTrackDto toDto(MunicipalTicketTrack t) {
    return new MunicipalPortalDtos.TicketTrackDto(
        t.getId(),
        t.getRemisionId(),
        t.getFirmLegalCaseId(),
        t.getCodigoCatastral(),
        t.getEstado(),
        t.getPortalEstado(),
        t.getPortalSolicitud(),
        t.getNextCheckAt(),
        t.getTicketReadyAt(),
        t.getNotifiedAt(),
        t.getLastError());
  }
}