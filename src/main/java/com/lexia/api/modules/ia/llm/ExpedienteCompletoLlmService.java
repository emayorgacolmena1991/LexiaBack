package com.lexia.api.modules.ia.llm;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.ia.llm.AnalisisDocumentoService.ExtraccionExpedienteCompleto;
import com.lexia.api.modules.ia.prompt.ProductPromptMapRepository;
import com.lexia.api.modules.ia.prompt.PromptRegistryService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Resuelve el prompt del producto y ejecuta la única llamada LLM del expediente. Sin caché en
 * memoria: la reutilización sale de lo persistido en BD ({@code title_study}/{@code extracted_data}).
 */
@Service
public class ExpedienteCompletoLlmService {

  public static final String DEFAULT_PROMPT_KEY = "PROMPT_DEFAULT";
  public static final String PROMPT_COTEJO_BASE = "PROMPT_COTEJO_BASE";
  static final String CANTON_NO_INDICADO = "NO INDICADO";
  static final ZoneId ZONA_ANALISIS = ZoneId.of("America/Guayaquil");
  /** MDC para que el log de caché de ClaudeAnalysisService sepa tenant y prompt. */
  public static final String MDC_TENANT = "lexia.tenant";
  public static final String MDC_PROMPT_KEY = "lexia.promptKey";
  private static final org.slf4j.Logger LOG =
      org.slf4j.LoggerFactory.getLogger(ExpedienteCompletoLlmService.class);

  private final AnalisisDocumentoService analisis;
  private final ProductPromptMapRepository productPromptMapRepository;
  private final PromptRegistryService promptRegistryService;
  private final ReglasCotejoService reglas;

  public ExpedienteCompletoLlmService(
      AnalisisDocumentoService analisis,
      ProductPromptMapRepository productPromptMapRepository,
      PromptRegistryService promptRegistryService,
      ReglasCotejoService reglas) {
    this.analisis = analisis;
    this.productPromptMapRepository = productPromptMapRepository;
    this.promptRegistryService = promptRegistryService;
    this.reglas = reglas;
  }

  /**
   * {@code condicionesConfirmadas}: las del caso (RequisitosService.condicionesConfirmadas); vacío
   * si el caso no está persistido (borrador).
   */
  public Ejecucion ejecutar(
      UUID tenantId,
      String ocrMarcado,
      String productCode,
      String canton,
      String contextoExpediente,
      Collection<String> condicionesConfirmadas) {
    if (!StringUtils.hasText(ocrMarcado)) {
      throw ApiException.badRequest("Sin texto OCR para procesar el expediente.");
    }
    if (!analisis.isConfigured()) {
      throw ApiException.badRequest("Proveedor LLM no configurado para análisis IA.");
    }
    String code = StringUtils.hasText(productCode) ? productCode.trim() : "";
    String promptKey =
        StringUtils.hasText(code)
            ? productPromptMapRepository
                .findPromptKeyByProductCode(code)
                .filter(StringUtils::hasText)
                .orElse(DEFAULT_PROMPT_KEY)
            : DEFAULT_PROMPT_KEY;
    // Sin cantón no se asume Guayaquil: el prompt lo dice y solo aplican requisitos generales.
    String cantonResuelto = StringUtils.hasText(canton) ? canton.trim() : CANTON_NO_INDICADO;
    if (!StringUtils.hasText(canton)) {
      LOG.warn("analisis-ia sin cantón producto={}: solo requisitos generales", code);
    }
    String ctx = contextoExpediente != null ? contextoExpediente : "";
    // Reglas IA y MIXTA activas: si hay alguna, va el prompt base con sus reglas; si no, el del producto.
    List<ReglasCotejoService.Regla> activas = new ArrayList<>();
    activas.addAll(
        reglas.activas(tenantId, code, canton, ReglasCotejoService.DECIDE_IA, condicionesConfirmadas));
    activas.addAll(
        reglas.activas(
            tenantId, code, canton, ReglasCotejoService.DECIDE_MIXTA, condicionesConfirmadas));
    String reglasTexto =
        activas.stream()
            .map(r -> "- " + r.codigo() + " [" + r.severidadBase() + "]: " + r.texto())
            .collect(Collectors.joining("\n"));
    if (!activas.isEmpty()) {
      promptKey = PROMPT_COTEJO_BASE;
    }
    // El system queda fijo (cacheable): contexto y fecha van en el mensaje user, antes del OCR.
    String prompt =
        promptRegistryService.resolvePrompt(
            promptKey,
            Map.of(
                "canton", cantonResuelto,
                "contextoExpediente", "",
                "reglasActivas", reglasTexto));
    String bloqueTramite =
        "<contexto_tramite>\nFECHA DE ANÁLISIS: "
            + LocalDate.now(ZONA_ANALISIS)
            + (ctx.isBlank() ? "" : "\n" + ctx)
            + "\n</contexto_tramite>\n\n";
    MDC.put(MDC_TENANT, String.valueOf(tenantId));
    MDC.put(MDC_PROMPT_KEY, promptKey);
    try {
      return new Ejecucion(
          promptKey, analisis.procesarExpedienteCompleto(bloqueTramite + ocrMarcado, prompt));
    } finally {
      MDC.remove(MDC_TENANT);
      MDC.remove(MDC_PROMPT_KEY);
    }
  }

  public record Ejecucion(String promptKey, ExtraccionExpedienteCompleto extraccion) {}
}
