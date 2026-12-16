package com.lexia.api.modules.notary.municipal.portal;

import com.lexia.api.modules.notary.municipal.MunicipalPortalConfig;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Implementación por defecto hasta integrar Playwright en el servidor. El login es simulado; la
 * búsqueda no devuelve filas (el barrido reintenta según configuración).
 */
@Component
@ConditionalOnProperty(
    name = "lexia.notary.municipal.portal-client",
    havingValue = "stub",
    matchIfMissing = true)
public class StubMunicipalPortalClient implements MunicipalPortalClient {

  private static final Logger LOG = LoggerFactory.getLogger(StubMunicipalPortalClient.class);

  @Override
  public MunicipalPortalSession login(
      MunicipalPortalConfig config, String logonIdentifier, String password) {
    LOG.info(
        "municipal-portal stub login tenantPortal={} user={}",
        config.getCode(),
        mask(logonIdentifier));
  return new MunicipalPortalSession("stub-" + UUID.randomUUID());
  }

  @Override
  public void logout(MunicipalPortalSession session) {
    LOG.debug("municipal-portal stub logout {}", session.sessionId());
  }

  @Override
  public List<MunicipalPortalRow> buscarPorCodigoCatastral(
      MunicipalPortalSession session, MunicipalPortalConfig config, String codigoCatastral) {
    LOG.debug(
        "municipal-portal stub buscar catastral={} session={}",
        codigoCatastral,
        session.sessionId());
    return List.of();
  }

  @Override
  public Optional<byte[]> descargarTicket(
      MunicipalPortalSession session, MunicipalPortalConfig config, MunicipalPortalRow row) {
    return Optional.empty();
  }

  private static String mask(String id) {
    if (id == null || id.length() < 4) {
      return "****";
    }
    return id.substring(0, 2) + "****" + id.substring(id.length() - 2);
  }
}