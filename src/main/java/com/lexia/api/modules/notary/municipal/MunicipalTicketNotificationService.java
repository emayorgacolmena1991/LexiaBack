package com.lexia.api.modules.notary.municipal;

import com.lexia.api.modules.identity.AppUser;
import com.lexia.api.modules.identity.AppUserRepository;
import com.lexia.api.modules.notifications.BrevoProperties;
import com.lexia.api.modules.notifications.EmailClient;
import com.lexia.api.modules.notifications.InAppNotificationService;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
public class MunicipalTicketNotificationService {

  private static final String NOTIF_TYPE = "municipal_ticket_listo";

  private final ObjectProvider<InAppNotificationService> inApp;
  private final EmailClient emailClient;
  private final BrevoProperties brevo;
  private final AppUserRepository users;

  public MunicipalTicketNotificationService(
      ObjectProvider<InAppNotificationService> inApp,
      EmailClient emailClient,
      BrevoProperties brevo,
      AppUserRepository users) {
    this.inApp = inApp;
    this.emailClient = emailClient;
    this.brevo = brevo;
    this.users = users;
  }

  public void notificarTicketListo(MunicipalTicketTrack track, String portalSolicitud) {
    UUID userId = track.getEmitidoPorUserId();
    if (userId == null) {
      return;
    }
    UUID firmTenant = track.getFirmTenantId();
    String href =
        brevo.getFrontendUrl()
            + "/escrituracion/expedientes/"
            + track.getFirmLegalCaseId();
    String dedupe = "municipal-ticket:" + track.getRemisionId();
    Map<String, String> params =
        Map.of(
            "solicitud", portalSolicitud == null ? "" : portalSolicitud,
            "catastral", track.getCodigoCatastral() == null ? "" : track.getCodigoCatastral());
    InAppNotificationService notifier = inApp.getIfAvailable();
    if (notifier != null) {
      notifier.notifyOperaciones(firmTenant, userId, NOTIF_TYPE, params, href, dedupe);
    }
    Optional<AppUser> user = users.findById(userId);
    user.ifPresent(
        u ->
            emailClient.send(
                u.getEmail(),
                u.getDisplayName(),
                "Orden de pago municipal lista · LEXIA",
                htmlBody(u.getDisplayName(), portalSolicitud, href)));
  }

  private static String htmlBody(String name, String solicitud, String href) {
    String s = solicitud == null || solicitud.isBlank() ? "su trámite" : solicitud;
    return """
        <p>Hola %s,</p>
        <p>La municipalidad emitió la orden de pago (ticket) para la solicitud <strong>%s</strong>.</p>
        <p>Ya puede descargarla desde LEXIA y realizar el pago.</p>
        <p><a href="%s">Abrir expediente en LEXIA</a></p>
        """
        .formatted(escape(name), escape(s), escape(href));
  }

  private static String escape(String raw) {
    if (raw == null) {
      return "";
    }
    return raw.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
  }
}