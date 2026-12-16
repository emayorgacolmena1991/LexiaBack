package com.lexia.api.modules.notary.municipal;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties(prefix = "lexia.notary.municipal")
public class MunicipalPortalProperties {

  /** Worker de barrido de tickets municipales. */
  private boolean enabled = true;

  /** Retardo entre ciclos del scheduler (ms). */
  private long sweepIntervalMs = 300_000L;

  /** Tiempo mínimo tras el envío a notaría antes de consultar el portal (minutos). */
  private int minWaitAfterSendMinutes = 180;

  /** Reintento tras consulta sin ticket (minutos). */
  private int recheckIntervalMinutes = 30;

  /** Tope de filas por tick y notaría (evita sesiones largas). */
  private int maxTracksPerSweep = 40;

  /** Playwright: navegador headless. */
  private boolean playwrightHeadless = true;

  /** Playwright: timeout por operación (ms). */
  private long playwrightTimeoutMs = 120_000L;

  /** Playwright: canal del navegador (vacío = chromium empaquetado). */
  private String playwrightBrowserChannel = "";

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public long getSweepIntervalMs() {
    return sweepIntervalMs;
  }

  public void setSweepIntervalMs(long sweepIntervalMs) {
    this.sweepIntervalMs = sweepIntervalMs;
  }

  public int getMinWaitAfterSendMinutes() {
    return minWaitAfterSendMinutes;
  }

  public void setMinWaitAfterSendMinutes(int minWaitAfterSendMinutes) {
    this.minWaitAfterSendMinutes = minWaitAfterSendMinutes;
  }

  public int getRecheckIntervalMinutes() {
    return recheckIntervalMinutes;
  }

  public void setRecheckIntervalMinutes(int recheckIntervalMinutes) {
    this.recheckIntervalMinutes = recheckIntervalMinutes;
  }

  public int getMaxTracksPerSweep() {
    return maxTracksPerSweep;
  }

  public void setMaxTracksPerSweep(int maxTracksPerSweep) {
    this.maxTracksPerSweep = maxTracksPerSweep;
  }

  public boolean isPlaywrightHeadless() {
    return playwrightHeadless;
  }

  public void setPlaywrightHeadless(boolean playwrightHeadless) {
    this.playwrightHeadless = playwrightHeadless;
  }

  public long getPlaywrightTimeoutMs() {
    return playwrightTimeoutMs;
  }

  public void setPlaywrightTimeoutMs(long playwrightTimeoutMs) {
    this.playwrightTimeoutMs = playwrightTimeoutMs;
  }

  public String getPlaywrightBrowserChannel() {
    return playwrightBrowserChannel;
  }

  public void setPlaywrightBrowserChannel(String playwrightBrowserChannel) {
    this.playwrightBrowserChannel = playwrightBrowserChannel;
  }
}