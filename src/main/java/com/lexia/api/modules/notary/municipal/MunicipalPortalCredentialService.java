package com.lexia.api.modules.notary.municipal;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.auth.SecretCipher;
import com.lexia.api.modules.identity.AuthorizationService;
import java.time.Instant;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class MunicipalPortalCredentialService {

  private final MunicipalPortalCredentialRepository credentials;
  private final MunicipalPortalConfigRepository configs;
  private final SecretCipher cipher;
  private final AuthorizationService authorization;

  public MunicipalPortalCredentialService(
      MunicipalPortalCredentialRepository credentials,
      MunicipalPortalConfigRepository configs,
      SecretCipher cipher,
      AuthorizationService authorization) {
    this.credentials = credentials;
    this.configs = configs;
    this.cipher = cipher;
    this.authorization = authorization;
  }

  @Transactional(readOnly = true)
  public MunicipalPortalDtos.CredentialStatusDto status(UUID notaryTenantId) {
    authorization.requirePermission("notaria:portal-municipal:leer");
    return credentials
        .findByNotaryTenantId(notaryTenantId)
        .map(this::toStatus)
        .orElse(
            new MunicipalPortalDtos.CredentialStatusDto(
                false, null, null, null, null, null));
  }

  @Transactional
  public MunicipalPortalDtos.CredentialStatusDto save(
      UUID notaryTenantId, MunicipalPortalDtos.SaveCredentialBody body) {
    authorization.requirePermission("notaria:portal-municipal:configurar");
    AuthPrincipal principal = AuthContext.require();
    if (!notaryTenantId.equals(principal.tenantId())) {
      throw new ApiException(
          HttpStatus.FORBIDDEN, "FORBIDDEN", "Solo la notaría activa puede guardar credenciales.");
    }
    if (body == null
        || body.logonIdentifier() == null
        || body.logonIdentifier().isBlank()
        || body.password() == null
        || body.password().isBlank()) {
      throw new ApiException(
          HttpStatus.BAD_REQUEST, "VALIDATION", "Usuario y contraseña del portal son obligatorios.");
    }
    configs
        .findById(MunicipalPortalCode.GUAYAQUIL_ALCABALA)
        .filter(MunicipalPortalConfig::isActive)
        .orElseThrow(
            () ->
                new ApiException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "PORTAL_UNAVAILABLE",
                    "Portal municipal no disponible."));
    String encrypted = cipher.encrypt(body.password().trim());
    Instant now = Instant.now();
    MunicipalPortalCredential row =
        credentials
            .findByNotaryTenantId(notaryTenantId)
            .map(
                existing -> {
                  existing.updateSecret(
                      body.logonIdentifier().trim(), encrypted, principal.userId(), now);
                  return existing;
                })
            .orElseGet(
                () ->
                    MunicipalPortalCredential.create(
                        notaryTenantId,
                        MunicipalPortalCode.GUAYAQUIL_ALCABALA,
                        body.logonIdentifier().trim(),
                        encrypted,
                        principal.userId(),
                        now));
    credentials.save(row);
    return toStatus(row);
  }

  @Transactional(readOnly = true)
  public MunicipalPortalCredential requireForWorker(UUID notaryTenantId) {
    return credentials
        .findByNotaryTenantId(notaryTenantId)
        .orElseThrow(
            () -> new IllegalStateException("Sin credenciales municipales para " + notaryTenantId));
  }

  public String decryptPassword(MunicipalPortalCredential credential) {
    return cipher.decrypt(credential.getPasswordCiphertext());
  }

  private MunicipalPortalDtos.CredentialStatusDto toStatus(MunicipalPortalCredential row) {
    return new MunicipalPortalDtos.CredentialStatusDto(
        true,
        maskLogon(row.getLogonIdentifier()),
        row.getConfiguredAt(),
        row.getLastLoginAt(),
        row.getLastLoginOk(),
        row.getLastLoginError());
  }

  private static String maskLogon(String id) {
    if (id == null || id.length() < 4) {
      return "****";
    }
    return id.substring(0, 2) + "••••" + id.substring(id.length() - 2);
  }
}