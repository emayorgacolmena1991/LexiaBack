package com.lexia.api.modules.ia.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.ia.prompt.PromptRegistryService;
import com.lexia.api.modules.ia.prompt.ProductPromptMapRepository;
import java.io.InputStream;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.yaml.snakeyaml.Yaml;

/**
 * Fase 5, 6 y 8: los prompts de cotejo no juzgan vigencias (las calcula Java); con reglas IA
 * activas el prompt base recibe esas reglas; contexto y fecha van en el mensaje user, no en el
 * system (que queda fijo para cachearse).
 */
@ExtendWith(MockitoExtension.class)
class ExpedienteCompletoLlmFechaTest {

  private static final UUID TENANT = UUID.fromString("b1000000-0000-7000-8000-000000000001");
  private static final Set<String> NO_COTEJO =
      Set.of("PROMPT_EXTRACCION_ACTO", "PROMPT_BIESS_CAPTURA", "PROMPT_REVISION_MINUTA_TERCERO");
  private static final String REGLA = "No juzgues vigencias";
  private static final List<String> LINEAS_VIEJAS =
      List.of(
          "Verifica vigencia",
          "Vigencia: la fecha de análisis",
          "está vencido si",
          "Usa los días de vigencia");
  private static final String OCR = "<expediente_ocr></expediente_ocr>";

  @Mock private AnalisisDocumentoService analisis;
  @Mock private ProductPromptMapRepository productos;
  @Mock private ReglasCotejoService reglas;

  @AfterEach
  void limpiarSesion() {
    AuthContext.clear();
  }

  private ExpedienteCompletoLlmService servicio() throws Exception {
    PromptRegistryService registry = new PromptRegistryService();
    registry.setPrompts(prompts());
    when(analisis.isConfigured()).thenReturn(true);
    return new ExpedienteCompletoLlmService(analisis, productos, registry, reglas);
  }

  @Test
  void systemSinContextoNiFechaYUserConAmbos() throws Exception {
    ExpedienteCompletoLlmService llm = servicio();
    when(productos.findPromptKeyByProductCode("VIV_TERMINADA_IND"))
        .thenReturn(Optional.of("PROMPT_VIV_INDIVIDUAL"));
    String hoy = LocalDate.now(ZoneId.of("America/Guayaquil")).toString();

    llm.ejecutar(TENANT, OCR, "VIV_TERMINADA_IND", "Guayaquil", "PARTES: JUAN PEREZ", Set.of());

    ArgumentCaptor<String> user = ArgumentCaptor.forClass(String.class);
    ArgumentCaptor<String> system = ArgumentCaptor.forClass(String.class);
    verify(analisis).procesarExpedienteCompleto(user.capture(), system.capture());
    assertTrue(user.getValue().startsWith("<contexto_tramite>\nFECHA DE ANÁLISIS: " + hoy), user.getValue());
    assertTrue(user.getValue().contains("PARTES: JUAN PEREZ"), user.getValue());
    assertTrue(user.getValue().endsWith(OCR), user.getValue());
    assertFalse(system.getValue().contains(hoy), "fecha fuera del system");
    assertFalse(system.getValue().contains("PARTES: JUAN PEREZ"), "contexto fuera del system");
    assertTrue(system.getValue().contains(REGLA), system.getValue());
    assertFalse(system.getValue().contains("${"), system.getValue());
  }

  /** Con reglas IA activas: prompt base + reglas; el del producto no se usa. */
  @Test
  void reglasIaActivasVanAlPromptBase() throws Exception {
    AuthContext.set(new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(), TENANT, UUID.randomUUID()));
    ExpedienteCompletoLlmService llm = servicio();
    when(productos.findPromptKeyByProductCode("VIV_TERMINADA_IND"))
        .thenReturn(Optional.of("PROMPT_VIV_INDIVIDUAL"));
    when(reglas.activas(eq(TENANT), eq("VIV_TERMINADA_IND"), eq("Guayaquil"), eq("IA"), any()))
        .thenReturn(List.of(new ReglasCotejoService.Regla("R03", "Vendedores = últimos titulares", "HIGH")));
    when(reglas.activas(eq(TENANT), eq("VIV_TERMINADA_IND"), eq("Guayaquil"), eq("MIXTA"), any()))
        .thenReturn(List.of());

    ExpedienteCompletoLlmService.Ejecucion ejecucion = llm.ejecutar(TENANT, OCR, "VIV_TERMINADA_IND", "Guayaquil", "", Set.of());

    ArgumentCaptor<String> system = ArgumentCaptor.forClass(String.class);
    verify(analisis).procesarExpedienteCompleto(anyString(), system.capture());
    assertEquals(ExpedienteCompletoLlmService.PROMPT_COTEJO_BASE, ejecucion.promptKey());
    assertTrue(system.getValue().contains("- R03 [HIGH]: Vendedores = últimos titulares"), system.getValue());
    assertFalse(system.getValue().contains("${"), system.getValue());
  }

  /** Regla por condición confirmada: las condiciones del caso llegan al repositorio de reglas. */
  @Test
  void reglaPorCondicionConfirmadaSeEnviaYVaAlPrompt() throws Exception {
    AuthContext.set(new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(), TENANT, UUID.randomUUID()));
    ExpedienteCompletoLlmService llm = servicio();
    when(productos.findPromptKeyByProductCode("VIV_TERMINADA_IND"))
        .thenReturn(Optional.of("PROMPT_VIV_INDIVIDUAL"));
    Set<String> condiciones = Set.of("DISOLUCION_SOCIEDAD_CONYUGAL");
    when(reglas.activas(eq(TENANT), eq("VIV_TERMINADA_IND"), eq("Guayaquil"), eq("IA"), eq(condiciones)))
        .thenReturn(List.of(new ReglasCotejoService.Regla("R07", "Cónyuge comparece", "HIGH")));
    when(reglas.activas(eq(TENANT), eq("VIV_TERMINADA_IND"), eq("Guayaquil"), eq("MIXTA"), eq(condiciones)))
        .thenReturn(List.of());

    ExpedienteCompletoLlmService.Ejecucion ejecucion =
        llm.ejecutar(TENANT, OCR, "VIV_TERMINADA_IND", "Guayaquil", "", condiciones);

    ArgumentCaptor<String> system = ArgumentCaptor.forClass(String.class);
    verify(analisis).procesarExpedienteCompleto(anyString(), system.capture());
    assertEquals(ExpedienteCompletoLlmService.PROMPT_COTEJO_BASE, ejecucion.promptKey());
    assertTrue(system.getValue().contains("- R07 [HIGH]: Cónyuge comparece"), system.getValue());
  }

  /** Falla si algún prompt de cotejo (incluido el base) vuelve a pedir juzgar vigencias. */
  @Test
  void ningunPromptDeCotejoPideJuzgarVigencias() throws Exception {
    int cotejo = 0;
    for (Map.Entry<String, String> e : prompts().entrySet()) {
      if (NO_COTEJO.contains(e.getKey())) {
        continue;
      }
      cotejo++;
      for (String vieja : LINEAS_VIEJAS) {
        assertFalse(e.getValue().contains(vieja), e.getKey() + ": " + vieja);
      }
      assertTrue(e.getValue().contains(REGLA), e.getKey());
    }
    assertEquals(12, cotejo, "11 prompts de producto + PROMPT_COTEJO_BASE");
  }

  @SuppressWarnings("unchecked")
  private static Map<String, String> prompts() throws Exception {
    try (InputStream in = ExpedienteCompletoLlmFechaTest.class.getResourceAsStream("/application.yml")) {
      Map<String, Object> raiz = new Yaml().load(in);
      Map<String, Object> lexia = (Map<String, Object>) raiz.get("lexia");
      Map<String, Object> raw = (Map<String, Object>) lexia.get("prompts");
      Map<String, String> out = new HashMap<>();
      raw.forEach((k, v) -> out.put(k, String.valueOf(v)));
      return out;
    }
  }
}
