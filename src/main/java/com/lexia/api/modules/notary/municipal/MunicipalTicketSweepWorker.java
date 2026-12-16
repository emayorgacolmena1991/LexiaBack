package com.lexia.api.modules.notary.municipal;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(name = "lexia.notary.municipal.enabled", havingValue = "true", matchIfMissing = true)
public class MunicipalTicketSweepWorker {

  private static final Logger LOG = LoggerFactory.getLogger(MunicipalTicketSweepWorker.class);

  private final MunicipalPortalCredentialRepository credentials;
  private final MunicipalTicketSweepService sweep;

  public MunicipalTicketSweepWorker(
      MunicipalPortalCredentialRepository credentials, MunicipalTicketSweepService sweep) {
    this.credentials = credentials;
    this.sweep = sweep;
  }

  @Scheduled(fixedDelayString = "${lexia.notary.municipal.sweep-interval-ms:300000}")
  public void poll() {
    List<MunicipalPortalCredential> configured =
        credentials.findByPortalCode(MunicipalPortalCode.GUAYAQUIL_ALCABALA);
    if (configured.isEmpty()) {
      return;
    }
    for (MunicipalPortalCredential credential : configured) {
      try {
        MunicipalPortalDtos.SweepResultDto result =
            sweep.sweepNotary(credential.getNotaryTenantId());
        if (result.tracksProcessed() > 0 || result.ticketsDownloaded() > 0) {
          LOG.info(
              "municipal sweep tenant={} sync={} proc={} tickets={}",
              credential.getNotaryTenantId(),
              result.tracksSynced(),
              result.tracksProcessed(),
              result.ticketsDownloaded());
        }
      } catch (RuntimeException ex) {
        LOG.warn(
            "municipal sweep error tenant={}: {}",
            credential.getNotaryTenantId(),
            ex.getMessage());
      }
    }
  }
}