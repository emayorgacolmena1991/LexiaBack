package com.lexia.api.modules.notary.municipal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(schema = "control", name = "municipal_portal_credential")
public class MunicipalPortalCredential {

  @Id
  @Column(name = "notary_tenant_id")
  private UUID notaryTenantId;

  @Column(name = "portal_code", nullable = false, length = 64)
  private String portalCode;

  @Column(name = "logon_identifier", nullable = false, length = 64)
  private String logonIdentifier;

  @Column(name = "password_ciphertext", nullable = false, columnDefinition = "text")
  private String passwordCiphertext;

  @Column(name = "configured_by_user_id", nullable = false)
  private UUID configuredByUserId;

  @Column(name = "configured_at", nullable = false)
  private Instant configuredAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Column(name = "last_login_at")
  private Instant lastLoginAt;

  @Column(name = "last_login_ok")
  private Boolean lastLoginOk;

  @Column(name = "last_login_error", columnDefinition = "text")
  private String lastLoginError;

  protected MunicipalPortalCredential() {}

  public static MunicipalPortalCredential create(
      UUID notaryTenantId,
      String portalCode,
      String logonIdentifier,
      String passwordCiphertext,
      UUID configuredByUserId,
      Instant now) {
    MunicipalPortalCredential c = new MunicipalPortalCredential();
    c.notaryTenantId = notaryTenantId;
    c.portalCode = portalCode;
    c.logonIdentifier = logonIdentifier;
    c.passwordCiphertext = passwordCiphertext;
    c.configuredByUserId = configuredByUserId;
    c.configuredAt = now;
    c.updatedAt = now;
    return c;
  }

  public void updateSecret(String logonIdentifier, String passwordCiphertext, UUID userId, Instant now) {
    this.logonIdentifier = logonIdentifier;
    this.passwordCiphertext = passwordCiphertext;
    this.configuredByUserId = userId;
    this.updatedAt = now;
  }

  public void recordLogin(Instant when, boolean ok, String error) {
    this.lastLoginAt = when;
    this.lastLoginOk = ok;
    this.lastLoginError = error;
    this.updatedAt = when;
  }

  public UUID getNotaryTenantId() {
    return notaryTenantId;
  }

  public String getPortalCode() {
    return portalCode;
  }

  public String getLogonIdentifier() {
    return logonIdentifier;
  }

  public String getPasswordCiphertext() {
    return passwordCiphertext;
  }

  public Instant getConfiguredAt() {
    return configuredAt;
  }

  public Instant getLastLoginAt() {
    return lastLoginAt;
  }

  public Boolean getLastLoginOk() {
    return lastLoginOk;
  }

  public String getLastLoginError() {
    return lastLoginError;
  }
}