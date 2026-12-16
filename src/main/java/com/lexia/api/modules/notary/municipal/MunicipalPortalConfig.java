package com.lexia.api.modules.notary.municipal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;

@Entity
@Table(schema = "control", name = "municipal_portal_config")
public class MunicipalPortalConfig {

  @Id
  @Column(name = "code", length = 64)
  private String code;

  @Column(name = "display_name", nullable = false, length = 200)
  private String displayName;

  @Column(name = "app_base_url", nullable = false, length = 512)
  private String appBaseUrl;

  @Column(name = "b2c_policy", nullable = false, length = 200)
  private String b2cPolicy;

  @Column(name = "oauth_client_id", nullable = false, length = 64)
  private String oauthClientId;

  @Column(name = "oauth_redirect_uri", nullable = false, length = 512)
  private String oauthRedirectUri;

  @Column(name = "oauth_scope", nullable = false, length = 512)
  private String oauthScope;

  @Column(name = "inbox_hash_path", nullable = false, length = 64)
  private String inboxHashPath;

  @Column(name = "filter_hash_path", nullable = false, length = 64)
  private String filterHashPath;

  @Column(name = "active", nullable = false)
  private boolean active;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected MunicipalPortalConfig() {}

  public String getCode() {
    return code;
  }

  public String getDisplayName() {
    return displayName;
  }

  public String getAppBaseUrl() {
    return appBaseUrl;
  }

  public String getB2cPolicy() {
    return b2cPolicy;
  }

  public String getOauthClientId() {
    return oauthClientId;
  }

  public String getOauthRedirectUri() {
    return oauthRedirectUri;
  }

  public String getOauthScope() {
    return oauthScope;
  }

  public String getInboxHashPath() {
    return inboxHashPath;
  }

  public String getFilterHashPath() {
    return filterHashPath;
  }

  public boolean isActive() {
    return active;
  }

  /** Base OAuth sin nonce/state/PKCE (efímeros en cada login del worker). */
  public String b2cAuthorityHost() {
    return "https://municipiogye.b2clogin.com/municipiogye.onmicrosoft.com/" + b2cPolicy;
  }
}