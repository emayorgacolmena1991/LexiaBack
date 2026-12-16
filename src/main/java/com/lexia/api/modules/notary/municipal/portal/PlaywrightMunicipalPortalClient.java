package com.lexia.api.modules.notary.municipal.portal;

import com.lexia.api.modules.notary.municipal.MunicipalPortalConfig;
import com.lexia.api.modules.notary.municipal.MunicipalPortalProperties;
import com.microsoft.playwright.Browser;
import com.microsoft.playwright.BrowserContext;
import com.microsoft.playwright.BrowserType;
import com.microsoft.playwright.Download;
import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.Playwright;
import com.microsoft.playwright.options.LoadState;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
    name = "lexia.notary.municipal.portal-client",
    havingValue = "playwright")
public class PlaywrightMunicipalPortalClient implements MunicipalPortalClient {

  private static final Logger LOG = LoggerFactory.getLogger(PlaywrightMunicipalPortalClient.class);

  private final MunicipalPortalProperties properties;
  private final ConcurrentHashMap<String, SessionHolder> sessions = new ConcurrentHashMap<>();

  public PlaywrightMunicipalPortalClient(MunicipalPortalProperties properties) {
    this.properties = properties;
  }

  @Override
  public MunicipalPortalSession login(
      MunicipalPortalConfig config, String logonIdentifier, String password) {
    String sessionId = UUID.randomUUID().toString();
    SessionHolder holder = new SessionHolder();
    try {
      holder.playwright = Playwright.create();
      BrowserType.LaunchOptions launch = new BrowserType.LaunchOptions().setHeadless(properties.isPlaywrightHeadless());
      if (properties.getPlaywrightBrowserChannel() != null
          && !properties.getPlaywrightBrowserChannel().isBlank()) {
        launch.setChannel(properties.getPlaywrightBrowserChannel().trim());
      }
      holder.browser = holder.playwright.chromium().launch(launch);
      holder.context =
          holder.browser.newContext(
              new Browser.NewContextOptions().setAcceptDownloads(true));
      holder.page = holder.context.newPage();
      holder.page.setDefaultTimeout(properties.getPlaywrightTimeoutMs());
      MunicipalOAuthPkce.AuthorizeRequest auth = MunicipalOAuthPkce.buildAuthorize(config);
      holder.page.navigate(auth.url());
      fillLogin(holder.page, logonIdentifier, password);
      holder.page.waitForURL(
          url -> url.contains("AlcabalaExt") || url.contains("azurewebsites.net"),
          new Page.WaitForURLOptions().setTimeout(properties.getPlaywrightTimeoutMs()));
      holder.page.waitForLoadState(LoadState.NETWORKIDLE);
      sessions.put(sessionId, holder);
      LOG.info("municipal-portal playwright login ok session={}", sessionId);
      return new MunicipalPortalSession(sessionId);
    } catch (RuntimeException ex) {
      holder.closeQuietly();
      throw new IllegalStateException("Login portal municipal fallo: " + ex.getMessage(), ex);
    }
  }

  @Override
  public void logout(MunicipalPortalSession session) {
    SessionHolder holder = sessions.remove(session.sessionId());
    if (holder != null) {
      holder.closeQuietly();
    }
  }

  @Override
  public List<MunicipalPortalRow> buscarPorCodigoCatastral(
      MunicipalPortalSession session, MunicipalPortalConfig config, String codigoCatastral) {
    SessionHolder holder = require(session);
    Page page = holder.page;
    String filterUrl = MunicipalOAuthPkce.hashUrl(config.getAppBaseUrl(), config.getFilterHashPath());
    page.navigate(filterUrl);
    page.waitForLoadState(LoadState.NETWORKIDLE);
    Locator catastralInput = locateCatastralInput(page);
    catastralInput.click();
    catastralInput.fill("");
    catastralInput.fill(codigoCatastral);
    page.getByRole(com.microsoft.playwright.options.AriaRole.BUTTON, new Page.GetByRoleOptions().setName("Aceptar")).click();
    page.waitForLoadState(LoadState.NETWORKIDLE);
    page.waitForTimeout(1500);
    return parseResultRows(page);
  }

  @Override
  public Optional<byte[]> descargarTicket(
      MunicipalPortalSession session, MunicipalPortalConfig config, MunicipalPortalRow row) {
    SessionHolder holder = require(session);
    Page page = holder.page;
    Locator rows = page.locator("table tbody tr, mat-row");
    int count = rows.count();
    for (int i = 0; i < count; i++) {
      Locator r = rows.nth(i);
      String text = r.innerText();
      if (row.solicitud() != null && !row.solicitud().isBlank() && !text.contains(row.solicitud())) {
        continue;
      }
      Locator verTicket =
          r.locator("[title='Ver Ticket'], [ng-reflect-message='Ver Ticket'], button[aria-label*='Ticket' i]").first();
      if (verTicket.count() == 0) {
        continue;
      }
      try {
        Download download =
            page.waitForDownload(
                new Page.WaitForDownloadOptions().setTimeout(properties.getPlaywrightTimeoutMs()),
                verTicket::click);
        try {
          byte[] bytes = Files.readAllBytes(download.path());
          if (bytes.length > 0) {
            return Optional.of(bytes);
          }
        } catch (java.io.IOException io) {
          throw new IllegalStateException("No se pudo leer el ticket descargado", io);
        }
      } catch (RuntimeException ex) {
        LOG.warn("descarga ticket solicitud {}: {}", row.solicitud(), ex.getMessage());
      }
    }
    return Optional.empty();
  }

    private SessionHolder require(MunicipalPortalSession session) {
    SessionHolder holder = sessions.get(session.sessionId());
    if (holder == null || holder.page == null) {
      throw new IllegalStateException("Sesion portal municipal expirada");
    }
    return holder;
  }

  private static void fillLogin(Page page, String logon, String password) {
    Locator user =
        page.locator(
            "#signInName, input[name='signInName'], input[placeholder*='dula' i], input[placeholder*='Pasaporte' i]")
            .first();
    user.waitFor();
    user.fill(logon);
    Locator pass = page.locator("#password, input[type='password']").first();
    pass.fill(password);
    Locator submit =
        page.locator("#next, button[type='submit'], input[type='submit']").first();
    submit.click();
  }

  private static Locator locateCatastralInput(Page page) {
    Locator byLabel = page.getByLabel("Codigo Catastral", new Page.GetByLabelOptions().setExact(false));
    if (byLabel.count() > 0) {
      return byLabel.first();
    }
  Locator byLabel2 = page.getByLabel("C\u00f3digo Catastral", new Page.GetByLabelOptions().setExact(false));
    if (byLabel2.count() > 0) {
      return byLabel2.first();
    }
    return page.locator("input[formcontrolname*='catastral' i], input[placeholder*='Catastral' i]").first();
  }

  private static List<MunicipalPortalRow> parseResultRows(Page page) {
    List<MunicipalPortalRow> out = new ArrayList<>();
    Locator rows = page.locator("table tbody tr, mat-row");
    int count = rows.count();
    for (int i = 0; i < count; i++) {
      Locator row = rows.nth(i);
      String text = row.innerText();
      if (text.isBlank()) {
        continue;
      }
      List<String> cells = row.locator("td, mat-cell").allInnerTexts();
      String tramite = cell(cells, 0);
      String solicitud = cell(cells, 1);
      String tipo = cell(cells, 2);
      String estado = findEstado(text, cells);
      boolean verTicket =
          row.locator("[title='Ver Ticket'], [ng-reflect-message='Ver Ticket']").count() > 0
              && text.toUpperCase(Locale.ROOT).contains("EMITIDA CEP");
      out.add(new MunicipalPortalRow(tramite, solicitud, tipo, estado, verTicket));
    }
    return out;
  }

  private static String cell(List<String> cells, int index) {
    if (cells == null || index >= cells.size()) {
      return "";
    }
    return cells.get(index).trim();
  }

  private static String findEstado(String rowText, List<String> cells) {
    String upper = rowText.toUpperCase(Locale.ROOT);
    if (upper.contains("EMITIDA CEP")) {
      return "EMITIDA CEP";
    }
    if (upper.contains("PAGADA")) {
      return "PAGADA";
    }
    for (String c : cells) {
      if (c.toUpperCase(Locale.ROOT).contains("EMITIDA") || c.toUpperCase(Locale.ROOT).contains("PAGADA")) {
        return c.trim();
      }
    }
    return cell(cells, 5);
  }

  private static final class SessionHolder {
    Playwright playwright;
    Browser browser;
    BrowserContext context;
    Page page;

    void closeQuietly() {
      try {
        if (context != null) {
          context.close();
        }
      } catch (RuntimeException ignored) {
      }
      try {
        if (browser != null) {
          browser.close();
        }
      } catch (RuntimeException ignored) {
      }
      try {
        if (playwright != null) {
          playwright.close();
        }
      } catch (RuntimeException ignored) {
      }
    }
  }

  // placeholder removed
}