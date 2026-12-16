package com.lexia.api.modules.notary.municipal;

import com.lexia.api.modules.notary.municipal.portal.MunicipalPortalClient;
import com.lexia.api.modules.notary.municipal.portal.MunicipalPortalRow;
import com.lexia.api.modules.notary.municipal.portal.MunicipalPortalSession;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class MunicipalPortalProbeService {

  private static final Logger LOG = LoggerFactory.getLogger(MunicipalPortalProbeService.class);

  private final MunicipalPortalConfigRepository configs;
  private final MunicipalPortalCredentialService credentialService;
  private final MunicipalPortalCredentialRepository credentials;
  private final MunicipalPortalClient portal;

  public MunicipalPortalProbeService(
      MunicipalPortalConfigRepository configs,
      MunicipalPortalCredentialService credentialService,
      MunicipalPortalCredentialRepository credentials,
      MunicipalPortalClient portal) {
    this.configs = configs;
    this.credentialService = credentialService;
    this.credentials = credentials;
    this.portal = portal;
  }

  public MunicipalPortalDtos.ProbarCatastralResultDto probarCatastral(
      UUID notaryTenantId, String codigoCatastral) {
    String codigo = MunicipalCodigoCatastralResolver.normalizeCatastral(codigoCatastral);
    if (codigo.isBlank()) {
      return new MunicipalPortalDtos.ProbarCatastralResultDto(
          codigo, false, List.of(), "Codigo catastral vacio");
    }
    MunicipalPortalConfig config =
        configs
            .findById(MunicipalPortalCode.GUAYAQUIL_ALCABALA)
            .filter(MunicipalPortalConfig::isActive)
            .orElseThrow(() -> new IllegalStateException("Portal municipal inactivo"));
    MunicipalPortalCredential credential =
        credentials
            .findByNotaryTenantId(notaryTenantId)
            .orElseThrow(
                () -> new IllegalStateException("Configure credenciales del portal en LEXIA"));
    String password = credentialService.decryptPassword(credential);
    MunicipalPortalSession session = null;
    try {
      session = portal.login(config, credential.getLogonIdentifier(), password);
      credential.recordLogin(Instant.now(), true, null);
      credentials.save(credential);
      List<MunicipalPortalRow> filas = portal.buscarPorCodigoCatastral(session, config, codigo);
      List<MunicipalPortalDtos.PortalRowDto> dtos =
          filas.stream()
              .map(
                  r ->
                      new MunicipalPortalDtos.PortalRowDto(
                          r.tramite(),
                          r.solicitud(),
                          r.tipo(),
                          r.estado(),
                          r.verTicketDisponible()))
              .toList();
      LOG.info(
          "Probe catastral {} notaria {} filas={}", codigo, notaryTenantId, dtos.size());
      return new MunicipalPortalDtos.ProbarCatastralResultDto(codigo, true, dtos, null);
    } catch (RuntimeException ex) {
      LOG.warn("Probe catastral {} fallo: {}", codigo, ex.getMessage());
      credential.recordLogin(Instant.now(), false, ex.getMessage());
      credentials.save(credential);
      return new MunicipalPortalDtos.ProbarCatastralResultDto(
          codigo, false, List.of(), ex.getMessage());
    } finally {
      if (session != null) {
        try {
          portal.logout(session);
        } catch (RuntimeException ignored) {
        }
      }
    }
  }
}