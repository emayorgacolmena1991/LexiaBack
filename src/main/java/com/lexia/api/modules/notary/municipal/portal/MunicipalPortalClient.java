package com.lexia.api.modules.notary.municipal.portal;

import com.lexia.api.modules.notary.municipal.MunicipalPortalConfig;
import java.util.List;
import java.util.Optional;

/** Acceso al portal municipal (login B2C + bandeja/filtro). Implementación real: automatización headless. */
public interface MunicipalPortalClient {

  MunicipalPortalSession login(
      MunicipalPortalConfig config, String logonIdentifier, String password);

  void logout(MunicipalPortalSession session);

  List<MunicipalPortalRow> buscarPorCodigoCatastral(
      MunicipalPortalSession session, MunicipalPortalConfig config, String codigoCatastral);

  Optional<byte[]> descargarTicket(
      MunicipalPortalSession session, MunicipalPortalConfig config, MunicipalPortalRow row);
}