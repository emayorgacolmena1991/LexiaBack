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
import java.util.regex.Pattern;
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
  // Frases que describen lo que hace Java (no la IA): se quitan del texto de reglas enviado al modelo.
  private static final Pattern FRASE_SISTEMA = Pattern.compile("(^|(?<=\\.)\\s+)El sistema[^.]*\\.");
  /** MDC para que el log de caché de ClaudeAnalysisService sepa tenant y prompt. */
  public static final String MDC_TENANT = "lexia.tenant";

  static final String CONTEXTO_HIPOTECA_BIESS =
      "El inmueble está hipotecado y eso es lo esperado: la hipoteca vigente (incluida la del BIESS)"
          + " se cancela con este crédito. Los vendedores son los titulares actuales inscritos. No"
          + " observes la hipoteca vigente ni la falta de su cancelación.";
  static final String CONTEXTO_SUSTITUCION =
      "El deudor es el titular inscrito y conserva el inmueble; no hay compraventa ni vendedor. La"
          + " hipoteca vigente con la entidad acreedora se sustituye por la del BIESS. El expediente"
          + " incluye documentos de la entidad acreedora actual (RUC, poder o nombramiento de su"
          + " representante, cédula del apoderado, cancelación o liquidación de la hipoteca): son parte"
          + " del trámite.";
  static final String CONTEXTO_COMPRAVENTA =
      "Compraventa de una vivienda construida; el inmueble debe estar libre de gravámenes al firmar.";
  static final String CONTEXTO_TRAMITE_REFUERZO =
      "La escritura de compraventa, la promesa, la hipoteca y el mutuo de ESTE trámite todavía no"
          + " existen: nunca observes su ausencia. El título a revisar es la escritura antecedente."
          + " El comprador o solicitante todavía no es titular: es normal que no aparezca en la historia"
          + " de dominio ni en la escritura antecedente. No observes su ausencia.";

  /** Bloque contexto_producto para el prompt base; vacío si el producto no tiene uno. */
  static String contextoProducto(String productCode) {
    String code = productCode == null ? "" : productCode.trim();
    String texto =
        switch (code) {
          case "VIV_HIPOTECADA_BIESS" -> CONTEXTO_HIPOTECA_BIESS;
          case "SUSTITUCION_HIPOTECA" -> CONTEXTO_SUSTITUCION;
          case "VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID",
              "VIV_TERMINADA_COMPANIA", "TERRENO_Y_VIVIENDA" -> CONTEXTO_COMPRAVENTA;
          default -> "";
        };
    return texto.isEmpty() ? "" : "<contexto_producto>\n" + texto + "\n</contexto_producto>";
  }

  /** Quita las oraciones que empiezan con "El sistema": la IA no calcula; Java sí. */
  static String textoParaIa(String texto) {
    return FRASE_SISTEMA.matcher(texto).replaceAll("").trim();
  }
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
    // Solo por condición y no confirmada: entran con "Aplica solo si…" para que la IA decida.
    activas.addAll(
        reglas.pendientesDeCondicion(tenantId, canton, ReglasCotejoService.DECIDE_IA, condicionesConfirmadas));
    activas.addAll(
        reglas.pendientesDeCondicion(tenantId, canton, ReglasCotejoService.DECIDE_MIXTA, condicionesConfirmadas));
    String reglasTexto =
        activas.stream()
            .map(r -> "- " + r.codigo() + " [" + r.severidadBase() + "]: " + textoParaIa(r.texto()))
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
                "contextoProducto", contextoProducto(code),
                "reglasActivas", reglasTexto));
    String bloqueTramite =
        "<contexto_tramite>\nFECHA DE ANÁLISIS: "
            + LocalDate.now(ZONA_ANALISIS)
            + "\n"
            + CONTEXTO_TRAMITE_REFUERZO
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
