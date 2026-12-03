package com.lexia.api.modules.expedientes.minutas;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lexia.api.common.api.ApiException;
import com.lexia.api.common.storage.ArchivoStorage;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.expedientes.caso.BorradorPromocionService;
import com.lexia.api.modules.expedientes.caso.LegalCase;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.expedientes.documentos.ExtractedData;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.BorradorGeneradoResponse;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.ContenidoMinutaResponse;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.CrearMinutaRequest;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.DatosBiessMinutaResponse;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.GuardarContenidoMinutaRequest;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.GuardarMinutaRequest;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.MinutaGuardadaResponse;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.MinutaItem;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.ParrafoEditado;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.PreviewMinutaRequest;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.VariablesMinutaResponse;
import com.lexia.api.modules.expedientes.minutas.DatosBiessMinuta.CampoPlantilla;
import com.lexia.api.modules.expedientes.minutas.ExpedienteVariablesService.Origenes;
import com.lexia.api.modules.expedientes.minutas.ExpedienteVariablesService.VariablesConsolidadas;
import com.lexia.api.modules.expedientes.escrituracion.core.MinutaDraft;
import com.lexia.api.modules.expedientes.escrituracion.core.MinutaDraftRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFile;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFileRepository;
import com.lexia.api.modules.expedientes.proceso.ProductTemplateRepository;
import com.lexia.api.modules.expedientes.reglas.ValidacionIaService;
import com.lexia.api.modules.ia.llm.AnalisisDocumentoService;
import com.lexia.api.modules.ia.llm.AnalisisDocumentoService.ExtraccionMinutaVivienda;
import com.lexia.api.modules.ia.ocr.OcrSessionCacheService;
import com.lexia.api.modules.ia.ocr.OcrSessionCacheService.OcrFileResult;
import com.lexia.api.modules.identity.AuthorizationService;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import com.lexia.api.modules.auth.AuthException;

/**
 * Orquesta: OCR consolidado → LLM (MinutaViviendaData) → poi-tl → archivo + {@link MinutaDraft}.
 * Extensible vía {@link MinutaTemplateCatalog}.
 */
@Service
public class MinutaGenerationService {

  private static final Logger LOG = LoggerFactory.getLogger(MinutaGenerationService.class);

  private final AuthorizationService authorization;
  private final LegalCaseRepository legalCases;
  private final WritingFileRepository writingFiles;
  private final MinutaDraftRepository minutaDrafts;
  private final ProductTemplateRepository templates;
  private final OcrSessionCacheService ocrCache;
  private final AnalisisDocumentoService analisis;
  private final MinutaTemplateCatalog catalog;
  private final DocxMinutaRenderer renderer;
  private final DatosBiessStore datosBiess;
  private final ExtractedDataRepository extractedData;
  private final ObjectMapper objectMapper;
  private final ArchivoStorage archivos;
  private final BorradorPromocionService promocion;
  private final MinutaDocxContenido contenido;
  private final ExpedienteVariablesService variablesService;
  private final DocxPdfConverter pdf;
  private final PrecioFormaPagoService precioFormaPago;

  /** Documentos extraídos del expediente (inmueble por prioridad, paso 5). */
  private final com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore documentosExtraidos;

  /** Extracción IA de la minuta, una por producto y plantilla (paso 5). */
  private final ExtraccionMinutaCache cacheExtraccion;

  private static final String MIME_DOCX =
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document";

  /**
   * Campos canónicos que cambia la captura BIESS / ingreso manual; lo único que se toca en un DOCX
   * editado (junto con sus tags alias en la plantilla).
   */
  static final List<String> TAGS_BIESS =
      Stream.concat(
              Arrays.stream(CampoPlantilla.values()).map(CampoPlantilla::tag),
              Stream.of("monto_prestamo_letras"))
          .toList();

  public MinutaGenerationService(
      AuthorizationService authorization,
      LegalCaseRepository legalCases,
      WritingFileRepository writingFiles,
      MinutaDraftRepository minutaDrafts,
      ProductTemplateRepository templates,
      OcrSessionCacheService ocrCache,
      AnalisisDocumentoService analisis,
      MinutaTemplateCatalog catalog,
      DocxMinutaRenderer renderer,
      DatosBiessStore datosBiess,
      ExtractedDataRepository extractedData,
      ObjectMapper objectMapper,
      ArchivoStorage archivos,
      BorradorPromocionService promocion,
      MinutaDocxContenido contenido,
      ExpedienteVariablesService variablesService,
      DocxPdfConverter pdf,
      PrecioFormaPagoService precioFormaPago,
      com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore documentosExtraidos,
      ExtraccionMinutaCache cacheExtraccion) {
    this.authorization = authorization;
    this.legalCases = legalCases;
    this.writingFiles = writingFiles;
    this.minutaDrafts = minutaDrafts;
    this.templates = templates;
    this.ocrCache = ocrCache;
    this.analisis = analisis;
    this.catalog = catalog;
    this.renderer = renderer;
    this.datosBiess = datosBiess;
    this.extractedData = extractedData;
    this.objectMapper = objectMapper;
    this.archivos = archivos;
    this.promocion = promocion;
    this.contenido = contenido;
    this.variablesService = variablesService;
    this.pdf = pdf;
    this.precioFormaPago = precioFormaPago;
    this.documentosExtraidos = documentosExtraidos;
    this.cacheExtraccion = cacheExtraccion;
  }

  // --- TICKET-INT-102: flujo data-driven (variables JSON → poi-tl → PDF de previsualización) ---

  /**
   * JSON unificado del acto para el panel de variables. Solo lectura: con borrador usa su payload +
   * BIESS guardado + overrides; sin borrador, el consolidado del expediente + BIESS (sin LLM).
   */
  @Transactional(readOnly = true)
  public VariablesMinutaResponse variables(UUID caseId, String tipoMinuta) {
    authorization.requirePermission("expedientes:caso:leer");
    UUID tenantId = AuthContext.require().tenantId();
    LegalCase legalCase = requireCase(caseId, tenantId);
    WritingFile file =
        writingFiles.findByCaseIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId).orElse(null);
    String product = productoDe(file, legalCase);
    String kind = normalizarKind(tipoMinuta);
    MinutaTemplateDescriptor descriptor = catalog.require(product, kind);
    MinutaDraft draft = file == null ? null : ultimoDraft(file, tenantId, kind);

    Map<String, String> overrides =
        draft == null ? Map.of() : variablesService.leerOverrides(draft.getOverrides());
    MinutaViviendaData base = draft == null ? null : datosExtraidos(draft, loadData(draft));
    if (base != null) {
      aplicarComparecientes(tenantId, caseId, base);
    }
    if (base == null) {
      base = new MinutaViviendaData();
      completarDesdeConsolidado(tenantId, caseId, base);
    }
    DatosBiessMinuta biess = datosBiess.cargar(caseId, tenantId);
    Map<String, String> precio = capaPrecio(tenantId, caseId, kind);
    MinutaViviendaData data = variablesService.fusionar(base, biess, precio, overrides);
    return respuestaVariables(
        draft,
        descriptor,
        variablesService.consolidar(descriptor, data),
        variablesService.origenes(descriptor, base, biess, precio, overrides),
        biess,
        avisosPlantilla(data));
  }

  /**
   * Aplica los overrides del panel, persiste el JSON final en el borrador (creándolo si no existe),
   * re-renderiza el .docx con poi-tl y devuelve el PDF de previsualización. El .docx que sirve la
   * descarga es exactamente el que se convirtió a PDF.
   */
  @Transactional
  public PreviewMinuta previsualizar(UUID caseId, String tipoMinuta, PreviewMinutaRequest request) {
    authorization.requirePermission("expedientes:caso:escribir");
    caseId = promocion.asegurarExpediente(caseId);
    UUID tenantId = AuthContext.require().tenantId();
    LegalCase legalCase = requireCase(caseId, tenantId);
    WritingFile file = requireWritingFile(caseId, tenantId);
    String product = productoDe(file, legalCase);
    if (!StringUtils.hasText(product)) {
      throw new AuthException(
          HttpStatus.CONFLICT, "NO_PRODUCT", "El expediente no tiene producto BIESS.");
    }
    String kind = normalizarKind(tipoMinuta);
    MinutaTemplateDescriptor descriptor = catalog.require(product, kind);

    MinutaDraft draft = ultimoDraft(file, tenantId, kind);
    MinutaViviendaData renderizado = draft == null ? null : loadData(draft);
    MinutaViviendaData base = draft == null ? null : datosExtraidos(draft, renderizado);
    if (base != null) {
      aplicarComparecientes(tenantId, caseId, base);
    }
    if (draft == null) {
      // Sin borrador, la vista previa lo crea: es generar. Un borrador existente se sigue viendo.
      base = datosBase(tenantId, caseId, legalCase, null, product, kind);
      draft = minutaDrafts.save(MinutaDraft.create(tenantId, file.getId(), product, kind));
    } else if (base == null) {
      LOG.info("Minuta {} sin datos persistidos; se reconstruyen desde el expediente", draft.getId());
      base = datosBase(tenantId, caseId, legalCase, null, product, kind);
    }

    Map<String, String> overrides = variablesService.leerOverrides(draft.getOverrides());
    variablesService.quitarOverrides(overrides, request == null ? null : request.restaurar());
    overrides.putAll(
        variablesService.normalizarOverrides(descriptor, request == null ? null : request.variables()));
    // La tienda BIESS solo guarda la captura: los cambios manuales viven en los overrides.
    DatosBiessMinuta biessGuardado = datosBiess.cargar(caseId, tenantId);
    Map<String, String> precio = capaPrecio(tenantId, caseId, kind);
    MinutaViviendaData data = variablesService.fusionar(base, biessGuardado, precio, overrides);

    byte[] docx =
        renderizarDataDriven(draft, descriptor, renderizado == null ? base : renderizado, data);
    guardarRender(draft, descriptor, docx, base, data, overrides);

    VariablesConsolidadas consolidadas = variablesService.consolidar(descriptor, data);
    byte[] pdfBytes = pdf.toPdf(docx);
    LOG.info(
        "Preview minuta case={} draft={} kind={} overrides={} pendientes={} pdfBytes={}",
        caseId,
        draft.getId(),
        kind,
        overrides.size(),
        consolidadas.variablesPendientes().size(),
        pdfBytes.length);
    return new PreviewMinuta(
        draft.getId(),
        pdfBytes,
        respuestaVariables(
            draft,
            descriptor,
            consolidadas,
            variablesService.origenes(descriptor, base, biessGuardado, precio, overrides),
            biessGuardado,
            avisosPlantilla(base)));
  }

  public record PreviewMinuta(UUID minutaId, byte[] pdf, VariablesMinutaResponse variables) {}

  /**
   * Variables finales del expediente (mismas capas que {@link #variables}) tomando la minuta
   * principal del producto: base de la carta de financiamiento y del informe legal. Sin minuta,
   * el consolidado del expediente + BIESS + precio. El permiso lo comprueba quien llama.
   */
  @Transactional(readOnly = true)
  public MinutaViviendaData datosConsolidados(UUID tenantId, UUID caseId) {
    LegalCase legalCase = requireCase(caseId, tenantId);
    WritingFile file =
        writingFiles.findByCaseIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId).orElse(null);
    String product = productoDe(file, legalCase);
    String kind =
        catalog.all().stream()
            .filter(d -> d.productCode().equalsIgnoreCase(product))
            .map(MinutaTemplateDescriptor::templateKind)
            .filter(k -> k.startsWith("MINUTA_"))
            .findFirst()
            .orElse(null);
    MinutaDraft draft = file == null || kind == null ? null : ultimoDraft(file, tenantId, kind);
    Map<String, String> overrides =
        draft == null ? Map.of() : variablesService.leerOverrides(draft.getOverrides());
    MinutaViviendaData base = draft == null ? null : datosExtraidos(draft, loadData(draft));
    if (base != null) {
      aplicarComparecientes(tenantId, caseId, base);
    } else {
      base = new MinutaViviendaData();
      completarDesdeConsolidado(tenantId, caseId, base);
    }
    DatosBiessMinuta biess = datosBiess.cargar(caseId, tenantId);
    Map<String, String> precio = capaPrecio(tenantId, caseId, kind);
    return variablesService.fusionar(base, biess, precio, overrides);
  }

  /** El payload del borrador es el dato renderizado; {@code base} y overrides conservan sus capas. */
  private void guardarRender(
      MinutaDraft draft,
      MinutaTemplateDescriptor descriptor,
      byte[] docx,
      MinutaViviendaData base,
      MinutaViviendaData data,
      Map<String, String> overrides) {
    String stored = persistDocx(draft, descriptor.fileName(), docx);
    persistData(draft, data);
    draft.setDatosExtraidos(json(base));
    draft.setOverrides(variablesService.escribirOverrides(overrides));
    draft.markGenerated(stored);
    minutaDrafts.save(draft);
  }

  /**
   * Render desde la plantilla con el JSON final; si el DOCX trae ediciones manuales (flujo
   * anterior) solo se parchean los tags cuyo valor cambió para no perder ese texto.
   */
  private byte[] renderizarDataDriven(
      MinutaDraft draft,
      MinutaTemplateDescriptor descriptor,
      MinutaViviendaData antes,
      MinutaViviendaData despues) {
    if (!draft.isEditedManually() || !StringUtils.hasText(draft.getStoragePath())) {
      return renderer.renderVivienda(descriptor, despues);
    }
    Map<String, Object> mapaAntes = antes.toTemplateMap();
    Map<String, Object> mapaDespues = despues.toTemplateMap();
    List<String> cambiados =
        mapaDespues.keySet().stream()
            .filter(c -> !String.valueOf(mapaAntes.get(c)).equals(String.valueOf(mapaDespues.get(c))))
            .toList();
    if (cambiados.isEmpty()) {
      return leerDocx(draft);
    }
    return contenido.actualizarValores(
        leerDocx(draft),
        renderer.plantilla(descriptor),
        renderer.valoresPorTag(descriptor, antes),
        renderer.valoresPorTag(descriptor, despues),
        renderer.tagsDeCampos(descriptor, cambiados));
  }

  private VariablesMinutaResponse respuestaVariables(
      MinutaDraft draft,
      MinutaTemplateDescriptor descriptor,
      VariablesConsolidadas c,
      Origenes origenes,
      DatosBiessMinuta biess,
      List<String> avisos) {
    return new VariablesMinutaResponse(
        draft == null ? null : draft.getId(),
        descriptor.templateKind(),
        descriptor.productCode(),
        draft == null ? null : draft.getStatus(),
        draft != null && draft.isEditedManually(),
        c.variables(),
        c.variablesPendientes(),
        c.etiquetas(),
        c.completo(),
        draft == null || !StringUtils.hasText(draft.getStoragePath())
            ? null
            : downloadUrl(draft.getId()),
        origenes.origenes(),
        origenes.valoresExtraidos(),
        biess == null || biess.isEmpty() ? null : biess,
        CampoPlantilla.mapa(),
        avisos);
  }

  /** Más otorgantes por parte de los que tienen tags en la plantilla: aviso, no bloquea. */
  static List<String> avisosPlantilla(MinutaViviendaData data) {
    if (data == null || data.getComparecientes().isEmpty()) {
      return List.of();
    }
    List<String> avisos = new java.util.ArrayList<>();
    for (String parte : List.of("VENDEDORA", "COMPRADORA")) {
      long n =
          data.getComparecientes().stream()
              .filter(p -> parte.equals(p.parte()))
              .filter(p -> !"REPRESENTANTE".equals(p.rol()) && !"APODERADO".equals(p.rol()))
              .count();
      if (n > com.lexia.api.modules.expedientes.comparecientes.ComparecientesService.MAX_EN_PLANTILLA) {
        avisos.add(
            "La plantilla admite hasta "
                + com.lexia.api.modules.expedientes.comparecientes.ComparecientesService.MAX_EN_PLANTILLA
                + ("VENDEDORA".equals(parte) ? " vendedores" : " compradores")
                + "; revise la minuta.");
      }
    }
    return avisos;
  }

  /**
   * Minuta y mutuo se extraen por separado y la IA puede dejar vacío en uno lo que llenó en el otro.
   * Completa solo lo vacío con el último borrador del otro documento del expediente (incluye lo que
   * el abogado corrigió a mano); nunca pisa un valor.
   */
  private void completarDesdeOtroDocumento(
      MinutaViviendaData base, WritingFile file, UUID tenantId, String kind) {
    MinutaDraft otro = null;
    for (MinutaDraft d :
        minutaDrafts.findByWritingFileIdAndTenantIdOrderByCreatedAtAsc(file.getId(), tenantId)) {
      if (!kind.equalsIgnoreCase(d.getTemplateKind()) && StringUtils.hasText(d.getPayload())) {
        otro = d;
      }
    }
    MinutaViviendaData fuente = loadData(otro);
    if (fuente == null) {
      return;
    }
    ObjectNode destino = objectMapper.valueToTree(base);
    ObjectNode origen = objectMapper.valueToTree(fuente);
    ObjectNode faltantes = objectMapper.createObjectNode();
    origen
        .fields()
        .forEachRemaining(
            e -> {
              JsonNode actual = destino.get(e.getKey());
              boolean vacio = actual == null || MinutaViviendaData.isMissing(actual.asText(""));
              if (vacio && e.getValue().isTextual() && !MinutaViviendaData.isMissing(e.getValue().asText())) {
                faltantes.set(e.getKey(), e.getValue());
              }
            });
    if (faltantes.isEmpty()) {
      return;
    }
    try {
      objectMapper.readerForUpdating(base).readValue(faltantes);
      LOG.info(
          "Minuta kind={}: {} campos completados desde el borrador {} ({})",
          kind,
          faltantes.size(),
          otro.getId(),
          otro.getTemplateKind());
    } catch (IOException e) {
      LOG.warn("No se pudo completar kind={} desde el otro documento: {}", kind, e.getMessage());
    }
  }

  private MinutaDraft ultimoDraft(WritingFile file, UUID tenantId, String kind) {
    MinutaDraft ultimo = null;
    for (MinutaDraft d :
        minutaDrafts.findByWritingFileIdAndTenantIdOrderByCreatedAtAsc(file.getId(), tenantId)) {
      if (kind.equalsIgnoreCase(d.getTemplateKind())) {
        ultimo = d;
      }
    }
    return ultimo;
  }

  private static String normalizarKind(String tipoMinuta) {
    return StringUtils.hasText(tipoMinuta)
        ? tipoMinuta.trim().toUpperCase(Locale.ROOT)
        : "MINUTA_COMPRAVENTA";
  }

  private static String productoDe(WritingFile file, LegalCase legalCase) {
    if (file != null && StringUtils.hasText(file.getProductCode())) {
      return file.getProductCode().trim();
    }
    return legalCase.getProductCode() == null ? "" : legalCase.getProductCode().trim();
  }

  private LegalCase requireCase(UUID caseId, UUID tenantId) {
    return legalCases
        .findByIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId)
        .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));
  }

  private WritingFile requireWritingFile(UUID caseId, UUID tenantId) {
    return writingFiles
        .findByCaseIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId)
        .orElseThrow(
            () ->
                new AuthException(
                    HttpStatus.CONFLICT,
                    "NO_WRITING_FILE",
                    "Configura el producto BIESS antes de previsualizar la minuta."));
  }

  public byte[] renderDocx(String productCode, String templateKind, MinutaViviendaData data) {
    return renderer.renderVivienda(catalog.require(productCode, templateKind), data);
  }

  @Transactional
  public MinutaItem generar(UUID caseId, CrearMinutaRequest request) {
    authorization.requirePermission("expedientes:caso:escribir");
    caseId = promocion.asegurarExpediente(caseId);
    UUID tenantId = AuthContext.require().tenantId();
    LegalCase legalCase =
        legalCases
            .findByIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId)
            .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));

    WritingFile file =
        writingFiles
            .findByCaseIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId)
            .orElseThrow(
                () ->
                    new AuthException(
                        HttpStatus.CONFLICT,
                        "NO_WRITING_FILE",
                        "Configura el producto BIESS antes de generar minutas."));

    String product =
        StringUtils.hasText(file.getProductCode())
            ? file.getProductCode().trim()
            : legalCase.getProductCode();
    if (!StringUtils.hasText(product)) {
      throw new AuthException(
          HttpStatus.CONFLICT, "NO_PRODUCT", "El expediente no tiene producto BIESS.");
    }

    String kind =
        request == null || !StringUtils.hasText(request.templateKind())
            ? "MINUTA_COMPRAVENTA"
            : request.templateKind().trim().toUpperCase(Locale.ROOT);

    boolean allowed =
        templates
            .findByTenantIdAndProductCodeAndActiveTrueOrderBySortOrderAsc(tenantId, product)
            .stream()
            .anyMatch(t -> kind.equals(t.getTemplateKind()) && !t.isCompanySuppliesCv());
    if (!allowed) {
      throw new AuthException(
          HttpStatus.BAD_REQUEST,
          "TEMPLATE_NOT_ALLOWED",
          "Plantilla no disponible para este producto (o la suministra la compañía): " + kind);
    }

    MinutaTemplateDescriptor descriptor = catalog.require(product, kind);
    MinutaViviendaData base =
        datosBase(
            tenantId,
            caseId,
            legalCase,
            request == null ? null : request.sessionId(),
            product,
            kind);
    completarDesdeOtroDocumento(base, file, tenantId, kind);
    MinutaDraft anterior = ultimoDraft(file, tenantId, kind);
    Map<String, String> overrides =
        variablesService.leerOverrides(anterior == null ? null : anterior.getOverrides());
    Map<String, String> precio = capaPrecio(tenantId, caseId, kind);
    MinutaViviendaData data =
        variablesService.fusionar(base, datosBiess.cargar(caseId, tenantId), precio, overrides);
    validarCriticos(descriptor, data, caseId);

    byte[] docx = renderer.renderVivienda(descriptor, data);
    MinutaDraft draft = minutaDrafts.save(MinutaDraft.create(tenantId, file.getId(), product, kind));
    guardarRender(draft, descriptor, docx, base, data, overrides);
    // La captura BIESS vive solo en extracted_data (grupo biess). No reescribirla desde
    // la extracción del expediente: eso borraba monto/tasa/plazo/cuota/apoderado al generar.

    List<String> pendientes = pendientes(descriptor, data);
    LOG.info(
        "Minuta generada case={} product={} kind={} draft={} bytes={} pendientes={}",
        caseId,
        product,
        kind,
        draft.getId(),
        docx.length,
        pendientes.size());

    return toItem(draft, pendientes);
  }

  @Transactional(readOnly = true)
  public DatosBiessMinutaResponse obtenerDatosBiess(UUID caseId, UUID minutaId) {
    authorization.requirePermission("expedientes:caso:leer");
    MinutaDraft draft = requireDraft(caseId, minutaId);
    MinutaViviendaData data = loadData(draft);
    List<String> pendientes =
        data == null
            ? List.of()
            : catalog
                .find(draft.getProductCode(), draft.getTemplateKind())
                .map(d -> pendientes(d, data))
                .orElse(List.of());
    return new DatosBiessMinutaResponse(
        toItem(draft, pendientes),
        data == null ? DatosBiessMinuta.empty() : DatosBiessMinuta.from(data));
  }

  /**
   * Re-renderiza el borrador con los datos BIESS (captura o manuales) sobre los datos ya extraídos
   * al generar la minuta. No vuelve a ejecutar OCR, cotejo ni validación del expediente.
   */
  @Transactional
  public DatosBiessMinutaResponse aplicarDatosBiess(
      UUID caseId, UUID minutaId, DatosBiessMinuta datos) {
    authorization.requirePermission("expedientes:caso:escribir");
    MinutaDraft draft = requireDraft(caseId, minutaId);
    MinutaTemplateDescriptor descriptor =
        catalog.require(draft.getProductCode(), draft.getTemplateKind());
    DatosBiessMinuta biess = datos == null ? DatosBiessMinuta.empty() : datos;

    MinutaViviendaData data = loadData(draft);
    if (data == null) {
      // Borradores generados antes de guardar los datos: se reconstruyen una única vez.
      LOG.info("Minuta {} sin datos persistidos; se reconstruyen desde el expediente", draft.getId());
      data = extraerDatosLegacy(caseId);
    }

    byte[] docx = aplicarBiess(draft, descriptor, data, biess, leerDocx(draft));
    String stored = persistDocx(draft, descriptor.fileName(), docx);
    persistData(draft, data);
    draft.markGenerated(stored);
    minutaDrafts.save(draft);
    datosBiess.guardar(draft.getTenantId(), caseId, DatosBiessMinuta.from(data));

    LOG.info(
        "Datos BIESS aplicados case={} draft={} kind={} editado={} bytes={}",
        caseId,
        draft.getId(),
        draft.getTemplateKind(),
        draft.isEditedManually(),
        docx.length);
    return new DatosBiessMinutaResponse(
        toItem(draft, pendientes(descriptor, data)), DatosBiessMinuta.from(data));
  }

  /**
   * Sustituye en el documento los campos BIESS: re-render completo desde la plantilla si el DOCX
   * no tiene ediciones manuales; si las tiene, solo se parchean los tags afectados sobre
   * {@code docxActual} para no perder el texto editado.
   */
  private byte[] aplicarBiess(
      MinutaDraft draft,
      MinutaTemplateDescriptor descriptor,
      MinutaViviendaData data,
      DatosBiessMinuta biess,
      byte[] docxActual) {
    Map<String, Object> antes = renderer.valoresPorTag(descriptor, data);
    for (CampoPlantilla campo : CampoPlantilla.values()) {
      campo.asignar(data, campo.valor(biess));
    }
    ExpedienteVariablesService.letrasDesdeMonto(data);
    return draft.isEditedManually()
        ? contenido.actualizarValores(
            docxActual,
            renderer.plantilla(descriptor),
            antes,
            renderer.valoresPorTag(descriptor, data),
            renderer.tagsDeCampos(descriptor, TAGS_BIESS))
        : renderer.renderVivienda(descriptor, data);
  }

  /**
   * Pipeline "Generar borrador": render determinístico (sin LLM sobre el texto legal) y payload
   * listo para el editor web: párrafos del DOCX + URL de descarga.
   */
  @Transactional
  public BorradorGeneradoResponse generarBorrador(
      UUID caseId, String tipoMinuta, CrearMinutaRequest request) {
    String sessionId = request == null ? null : request.sessionId();
    MinutaItem item = generar(caseId, new CrearMinutaRequest(tipoMinuta, sessionId));
    MinutaDraft draft =
        minutaDrafts.findById(item.id()).orElseThrow(() -> ApiException.notFound("Minuta no encontrada."));
    byte[] docx = leerDocx(draft);
    return new BorradorGeneradoResponse(
        draft.getId(),
        draft.getStatus(),
        item,
        draft.isEditedManually(),
        contenido.leer(docx),
        DatosBiessMinuta.from(loadData(draft)),
        downloadUrl(draft.getId()));
  }

  /**
   * "Guardar" del editor: texto editado por párrafo + datos BIESS del panel lateral en una sola
   * operación; el DOCX resultante es el que sirve la descarga.
   */
  @Transactional
  public MinutaGuardadaResponse guardar(UUID caseId, UUID minutaId, GuardarMinutaRequest request) {
    authorization.requirePermission("expedientes:caso:escribir");
    MinutaDraft draft = requireDraft(caseId, minutaId);
    MinutaTemplateDescriptor descriptor =
        catalog.require(draft.getProductCode(), draft.getTemplateKind());
    List<ParrafoEditado> cambios =
        request == null || request.parrafos() == null ? List.of() : request.parrafos();

    byte[] docx = leerDocx(draft);
    if (!cambios.isEmpty()) {
      docx = contenido.editar(docx, cambios);
      draft.markEditedManually();
    }

    MinutaViviendaData data = loadData(draft);
    if (data == null) {
      LOG.info("Minuta {} sin datos persistidos; se reconstruyen desde el expediente", draft.getId());
      data = extraerDatosLegacy(caseId);
    }
    DatosBiessMinuta biess = request == null ? null : request.datosBiess();
    boolean biessCambia = biess != null && !biess.equals(DatosBiessMinuta.from(data));
    if (biessCambia) {
      docx = aplicarBiess(draft, descriptor, data, biess, docx);
    }

    String stored = persistDocx(draft, descriptor.fileName(), docx);
    persistData(draft, data);
    draft.markGenerated(stored);
    minutaDrafts.save(draft);
    if (biessCambia) {
      datosBiess.guardar(draft.getTenantId(), caseId, DatosBiessMinuta.from(data));
    }
    LOG.info(
        "Minuta guardada case={} draft={} parrafos={} biess={} bytes={}",
        caseId,
        draft.getId(),
        cambios.size(),
        biessCambia,
        docx.length);
    return new MinutaGuardadaResponse(
        toItem(draft, pendientes(descriptor, data)),
        draft.isEditedManually(),
        contenido.leer(docx),
        DatosBiessMinuta.from(data),
        downloadUrl(draft.getId()));
  }

  /** Descarga por id de minuta (sin expediente en la ruta); resuelve el expediente desde el draft. */
  @Transactional(readOnly = true)
  public DownloadedMinuta descargarPorMinuta(UUID minutaId) {
    return descargar(caseIdDe(minutaId), minutaId);
  }

  @Transactional
  public MinutaGuardadaResponse guardarPorMinuta(UUID minutaId, GuardarMinutaRequest request) {
    return guardar(caseIdDe(minutaId), minutaId, request);
  }

  private UUID caseIdDe(UUID minutaId) {
    UUID tenantId = AuthContext.require().tenantId();
    MinutaDraft draft =
        minutaDrafts
            .findById(minutaId)
            .filter(m -> tenantId.equals(m.getTenantId()))
            .orElseThrow(() -> ApiException.notFound("Minuta no encontrada."));
    return writingFiles
        .findById(draft.getWritingFileId())
        .map(WritingFile::getCaseId)
        .orElseThrow(() -> ApiException.notFound("Escrituración no encontrada."));
  }

  public static String downloadUrl(UUID minutaId) {
    return "/api/v1/minutas/" + minutaId + "/download";
  }

  /** Párrafos del DOCX guardado: el mismo archivo que devuelve la descarga. */
  @Transactional(readOnly = true)
  public ContenidoMinutaResponse obtenerContenido(UUID caseId, UUID minutaId) {
    authorization.requirePermission("expedientes:caso:leer");
    MinutaDraft draft = requireDraft(caseId, minutaId);
    return contenidoResponse(draft, leerDocx(draft));
  }

  /** Guarda el texto editado sobre el mismo DOCX y marca el borrador como editado a mano. */
  @Transactional
  public ContenidoMinutaResponse guardarContenido(
      UUID caseId, UUID minutaId, GuardarContenidoMinutaRequest request) {
    authorization.requirePermission("expedientes:caso:escribir");
    MinutaDraft draft = requireDraft(caseId, minutaId);
    List<ParrafoEditado> cambios =
        request == null || request.parrafos() == null ? List.of() : request.parrafos();
    byte[] docx = contenido.editar(leerDocx(draft), cambios);
    String fileName =
        catalog
            .find(draft.getProductCode(), draft.getTemplateKind())
            .map(MinutaTemplateDescriptor::fileName)
            .orElse("minuta.docx");
    String stored = persistDocx(draft, fileName, docx);
    if (!cambios.isEmpty()) {
      draft.markEditedManually();
    }
    draft.markGenerated(stored);
    minutaDrafts.save(draft);
    LOG.info(
        "Contenido de minuta guardado case={} draft={} parrafos={} bytes={}",
        caseId,
        draft.getId(),
        cambios.size(),
        docx.length);
    return contenidoResponse(draft, docx);
  }

  private ContenidoMinutaResponse contenidoResponse(MinutaDraft draft, byte[] docx) {
    MinutaViviendaData data = loadData(draft);
    List<String> pendientes =
        data == null
            ? List.of()
            : catalog
                .find(draft.getProductCode(), draft.getTemplateKind())
                .map(d -> pendientes(d, data))
                .orElse(List.of());
    return new ContenidoMinutaResponse(
        toItem(draft, pendientes), draft.isEditedManually(), contenido.leer(docx));
  }

  /** Bytes del .docx. Solo sirve borradores del tenant de la sesión. */
  public byte[] leerDocx(MinutaDraft draft) {
    if (draft == null || !AuthContext.require().tenantId().equals(draft.getTenantId())) {
      throw ApiException.notFound("Minuta no encontrada.");
    }
    if (!StringUtils.hasText(draft.getStoragePath())) {
      throw ApiException.badRequest("La minuta aún no tiene archivo generado.");
    }
    return archivos.leer(draft.getStoragePath());
  }

  @Transactional(readOnly = true)
  public DownloadedMinuta descargar(UUID caseId, UUID minutaId) {
    authorization.requirePermission("expedientes:caso:leer");
    MinutaDraft draft = requireDraft(caseId, minutaId);
    exigirPrecioCompraventa(draft.getTenantId(), caseId, draft.getTemplateKind());
    byte[] bytes = leerDocx(draft);
    String fileName =
        catalog
            .find(draft.getProductCode(), draft.getTemplateKind())
            .map(MinutaTemplateDescriptor::fileName)
            .orElse("minuta.docx");
    return new DownloadedMinuta(fileName, bytes);
  }

  /**
   * Nombre del .docx tal como se guardó, sin el prefijo {@code {draftId}_} ni el {@code {uuid}_}
   * de la clave. Sirve claves nuevas y rutas absolutas heredadas.
   */
  public static String nombreGuardado(MinutaDraft draft) {
    String ruta = draft.getStoragePath();
    String nombre = ruta.substring(Math.max(ruta.lastIndexOf('/'), ruta.lastIndexOf('\\')) + 1);
    String prefijo = draft.getId() + "_";
    if (nombre.startsWith(prefijo)) {
      nombre = nombre.substring(prefijo.length());
    }
    if (nombre.length() > 37 && nombre.charAt(36) == '_' && esUuid(nombre.substring(0, 36))) {
      nombre = nombre.substring(37);
    }
    return nombre;
  }

  private static boolean esUuid(String texto) {
    try {
      return UUID.fromString(texto).toString().equalsIgnoreCase(texto);
    } catch (IllegalArgumentException e) {
      return false;
    }
  }

  /** Payload en BD ({@code null} si el borrador no lo tiene: el llamador lo reconstruye). */
  public MinutaViviendaData leerDatos(MinutaDraft draft) {
    return loadData(draft);
  }

  public static MinutaItem toItem(MinutaDraft draft) {
    return toItem(draft, List.of());
  }

  private static MinutaItem toItem(MinutaDraft draft, List<String> camposPendientes) {
    return new MinutaItem(
        draft.getId(),
        draft.getTemplateKind(),
        draft.getProductCode(),
        draft.getStatus(),
        StringUtils.hasText(draft.getStoragePath()),
        camposPendientes);
  }

  public record DownloadedMinuta(String fileName, byte[] bytes) {}

  private List<String> pendientes(MinutaTemplateDescriptor descriptor, MinutaViviendaData data) {
    return renderer.camposPendientes(descriptor, data).stream()
        .map(MinutaViviendaData::etiqueta)
        .toList();
  }

  /** Sin precio, la vista previa marca el precio, entrada, saldo y forma de pago como pendientes. */
  private Map<String, String> capaPrecio(UUID tenantId, UUID caseId, String kind) {
    Map<String, String> capa = precioFormaPago.capa(tenantId, caseId);
    if (!"MINUTA_COMPRAVENTA".equals(kind) || PrecioFormaPago.tienePrecio(capa)) {
      return capa;
    }
    Map<String, String> out = new LinkedHashMap<>(capa);
    for (String tag : PrecioFormaPago.CAPA) {
      if (!StringUtils.hasText(out.get(tag))) {
        out.put(tag, MinutaViviendaData.PRECIO_PENDIENTE);
      }
    }
    return out;
  }

  private void exigirPrecioCompraventa(UUID tenantId, UUID caseId, String kind) {
    if (!"MINUTA_COMPRAVENTA".equals(kind)) {
      return;
    }
    if (PrecioFormaPago.tienePrecio(precioFormaPago.capa(tenantId, caseId))) {
      return;
    }
    throw new ApiException(
        HttpStatus.BAD_REQUEST,
        "PRECIO_REQUERIDO",
        "Registra el precio de venta en el apartado Precio y forma de pago del expediente antes de generar la minuta de compraventa.");
  }

  /**
   * Criticos del descriptor: por ahora solo se registran; no bloquean la generación (quedan como
   * nodata / camposPendientes en la respuesta).
   */
  private static void validarCriticos(
      MinutaTemplateDescriptor descriptor, MinutaViviendaData data, UUID caseId) {
    var map = data.toTemplateMap();
    List<String> faltantes =
        descriptor.requiredFields().stream()
            .filter(campo -> MinutaViviendaData.isMissing(map.get(campo)))
            .toList();
    // ponytail: techo = permite DOCX con huecos; volver a 422 MINUTA_DATOS_FALTANTES cuando el flujo
    // de captura BIESS/OCR esté estable.
    if (!faltantes.isEmpty()) {
      LOG.warn(
          "Minuta case={} kind={} generada con críticos faltantes: {}",
          caseId,
          descriptor.templateKind(),
          faltantes);
    }
  }

  /**
   * Datos del documento sin depender del LLM: la extracción IA (si está disponible) es solo un
   * enriquecimiento; el consolidado del expediente y la captura BIESS guardada completan el resto.
   */
  private MinutaViviendaData datosBase(
      UUID tenantId,
      UUID caseId,
      LegalCase legalCase,
      String sessionIdHint,
      String productCode,
      String templateKind) {
    // Primero el expediente (consolidado, documentos, BIESS). La IA solo entra si quedan huecos
    // de la plantilla, y su resultado se reutiliza para la misma plantilla del expediente.
    MinutaViviendaData sinIa = new MinutaViviendaData();
    completarDesdeExpediente(tenantId, caseId, sinIa);
    MinutaViviendaData data =
        faltanCamposDePlantilla(productCode, templateKind, sinIa)
            ? extraerConIaCacheada(tenantId, caseId, legalCase, sessionIdHint, productCode, templateKind)
            : new MinutaViviendaData();
    completarDesdeExpediente(tenantId, caseId, data);
    ExpedienteVariablesService.letrasDesdeMonto(data);
    return data;
  }

  private void completarDesdeExpediente(UUID tenantId, UUID caseId, MinutaViviendaData data) {
    completarDesdeConsolidado(tenantId, caseId, data);
    completarDesdeDocumentos(tenantId, caseId, data);
    aplicarDatosBiessGuardados(tenantId, caseId, data);
  }

  /** Sin plantilla conocida se extrae como antes. */
  private boolean faltanCamposDePlantilla(
      String productCode, String templateKind, MinutaViviendaData data) {
    if (templateKind == null) {
      return true;
    }
    Map<String, Object> campos = data.toTemplateMap();
    return catalog
        .find(productCode, templateKind)
        .map(
            d ->
                d.requiredFields().stream()
                    .anyMatch(campo -> MinutaViviendaData.isMissing(campos.get(campo))))
        .orElse(true);
  }

  /** Extracción de la plantilla: se reutiliza de la caché si ya existe para este expediente. */
  MinutaViviendaData extraerConIaCacheada(
      UUID tenantId,
      UUID caseId,
      LegalCase legalCase,
      String sessionIdHint,
      String productCode,
      String templateKind) {
    Optional<MinutaViviendaData> enCache =
        cacheExtraccion.leer(tenantId, caseId, productCode, templateKind);
    if (enCache.isPresent()) {
      LOG.info("Minuta case={} kind={}: extracción IA desde caché", caseId, templateKind);
      return enCache.get();
    }
    Optional<MinutaViviendaData> extraido =
        extraerConIa(legalCase, sessionIdHint, productCode, templateKind);
    extraido.ifPresent(d -> cacheExtraccion.guardar(tenantId, caseId, productCode, templateKind, d));
    return extraido.orElseGet(MinutaViviendaData::new);
  }

  /** Vacío si no hay extracción utilizable (sin LLM, sin OCR, error o excepción). */
  private Optional<MinutaViviendaData> extraerConIa(
      LegalCase legalCase, String sessionIdHint, String productCode, String templateKind) {
    if (!analisis.isConfigured()) {
      LOG.info("Minuta case={}: LLM no configurado, se usa solo el expediente", legalCase.getId());
      return Optional.empty();
    }
    String ocr = findOcrConsolidated(legalCase, sessionIdHint);
    if (ocr == null) {
      LOG.info("Minuta case={}: sin OCR consolidado, se omite la extracción IA", legalCase.getId());
      return Optional.empty();
    }
    try {
      ExtraccionMinutaVivienda extraccion =
          analisis.extraerMinutaVivienda(ocr, productCode, templateKind);
      if (extraccion == null || "ERROR".equals(extraccion.estado()) || extraccion.data() == null) {
        LOG.warn(
            "Minuta case={}: extracción IA no disponible ({}); se usa solo el expediente",
            legalCase.getId(),
            extraccion == null ? "sin respuesta" : extraccion.motivo());
        return Optional.empty();
      }
      return Optional.of(extraccion.data());
    } catch (RuntimeException e) {
      LOG.warn(
          "Minuta case={}: fallo del LLM ({}); se usa solo el expediente",
          legalCase.getId(),
          e.getMessage());
      return Optional.empty();
    }
  }

  /**
   * Respaldo con el consolidado del estudio IA ({@code extracted_data}): solo completa lo que la
   * extracción de minuta dejó vacío.
   */
  /** Opcional (setter): lista de comparecientes del expediente. */
  private org.springframework.beans.factory.ObjectProvider<
          com.lexia.api.modules.expedientes.comparecientes.ComparecientesService>
      comparecientes;

  @org.springframework.beans.factory.annotation.Autowired
  void setComparecientes(
      org.springframework.beans.factory.ObjectProvider<
              com.lexia.api.modules.expedientes.comparecientes.ComparecientesService>
          comparecientes) {
    this.comparecientes = comparecientes;
  }

  /**
   * Los tags actuales ({@code _1}, {@code _2}, vendedor y cónyuge del vendedor) salen de la lista de
   * comparecientes en orden, sin cambiar las plantillas; además {@code compradores_texto},
   * {@code vendedores_texto} y la lista completa para la notaría. Sin lista no toca nada.
   */
  private void aplicarComparecientes(UUID tenantId, UUID caseId, MinutaViviendaData data) {
    legalCases
        .findByIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId)
        .ifPresent(c -> data.setNip(c.getNumeroInstancia()));
    if (comparecientes == null) {
      return;
    }
    var service = comparecientes.getIfAvailable();
    if (service != null) {
      com.lexia.api.modules.expedientes.comparecientes.ComparecientesMinuta.aplicar(
          data, service.filas(tenantId, caseId));
    }
  }

  private void completarDesdeConsolidado(UUID tenantId, UUID caseId, MinutaViviendaData data) {
    aplicarComparecientes(tenantId, caseId, data);
    Map<String, String> consolidado = new HashMap<>();
    for (ExtractedData row :
        extractedData.findByCaseIdAndTenantIdOrderByFieldLabelAsc(caseId, tenantId)) {
      if (row.getFieldLabel() != null && StringUtils.hasText(row.getFieldValue())) {
        consolidado.put(row.getFieldLabel(), row.getFieldValue().trim());
      }
    }
    if (consolidado.isEmpty()) {
      return;
    }
    completar(data.getNombreConyuge1(), consolidado.get("comprador.nombres"), data::setNombreConyuge1);
    completar(data.getCedulaConyuge1(), consolidado.get("comprador.cedula"), data::setCedulaConyuge1);
    completar(data.getEstadoCivil(), consolidado.get("comprador.estadoCivil"), data::setEstadoCivil);
    completar(data.getNombreVendedor(), consolidado.get("vendedor.nombres"), data::setNombreVendedor);
    completar(data.getCedulaVendedor(), consolidado.get("vendedor.cedula"), data::setCedulaVendedor);
    completar(
        data.getEstadoCivilVendedor(),
        consolidado.get("vendedor.estadoCivil"),
        data::setEstadoCivilVendedor);
    completar(
        data.getClaveCatastral(), consolidado.get("inmueble.claveCatastral"), data::setClaveCatastral);
    completar(
        data.getAvaluoInmueble(),
        montoConDecimales(consolidado.get("inmueble.avaluo")),
        data::setAvaluoInmueble);
  }

  /** Captura BIESS ya guardada en el expediente (p. ej. al generar la minuta antes que el mutuo). */
  private void aplicarDatosBiessGuardados(UUID tenantId, UUID caseId, MinutaViviendaData data) {
    DatosBiessMinuta guardados = datosBiess.cargar(caseId, tenantId);
    if (guardados == null) {
      return;
    }
    for (CampoPlantilla campo : CampoPlantilla.values()) {
      String valor = campo.valor(guardados);
      if (StringUtils.hasText(valor)) {
        campo.asignar(data, valor);
      }
    }
  }

  /**
   * Huecos del inmueble (cantón, parroquia, provincia, linderos, superficie y descripciones): se
   * toman de los documentos del expediente por prioridad. No sobrescribe lo que ya trae la extracción.
   */
  private void completarDesdeDocumentos(UUID tenantId, UUID caseId, MinutaViviendaData data) {
    if (documentosExtraidos == null) {
      return;
    }
    List<InmuebleCanonico.Fuente> fuentes =
        documentosExtraidos.cargar(caseId, tenantId).stream()
            .map(
                d ->
                    new InmuebleCanonico.Fuente(
                        d.tipoDocumento(), d.documentoId(), d.datosClave()))
            .toList();
    // Discrepancias: se registran en el dictamen al analizar (IaAnalysisService), no aquí.
    Map<String, String> etiquetas = new HashMap<>();
    for (ExtractedData row :
        extractedData.findByCaseIdAndTenantIdOrderByFieldLabelAsc(caseId, tenantId)) {
      if (row.getFieldLabel() != null && row.getFieldLabel().startsWith("inmueble.")) {
        etiquetas.put(row.getFieldLabel(), row.getFieldValue());
      }
    }
    Map<String, InmuebleCanonico.Valor> delLlm = new HashMap<>();
    for (InmuebleCanonico.Campo campo : InmuebleCanonico.CAMPOS) {
      String valor = etiquetas.get("inmueble." + campo.llm());
      if (StringUtils.hasText(valor)) {
        delLlm.put(
            campo.clave(),
            new InmuebleCanonico.Valor(
                valor.trim(), etiquetas.get("inmueble." + campo.llm() + ".fuente")));
      }
    }
    InmuebleCanonico.Resultado r = InmuebleCanonico.resolver(delLlm, fuentes);
    completar(data.getCantonInmueble(), valorDe(r, "canton_inmueble"), data::setCantonInmueble);
    completar(data.getParroquiaInmueble(), valorDe(r, "parroquia_inmueble"), data::setParroquiaInmueble);
    completar(data.getProvinciaInmueble(), valorDe(r, "provincia_inmueble"), data::setProvinciaInmueble);
    completar(data.getLinderoNorte(), valorDe(r, "lindero_norte"), data::setLinderoNorte);
    completar(data.getLinderoSur(), valorDe(r, "lindero_sur"), data::setLinderoSur);
    completar(data.getLinderoEste(), valorDe(r, "lindero_este"), data::setLinderoEste);
    completar(data.getLinderoOeste(), valorDe(r, "lindero_oeste"), data::setLinderoOeste);
    completar(data.getSuperficieM2(), valorDe(r, "superficie_m2"), data::setSuperficieM2);
    completar(
        data.getDescripcionInmueblesAntecedentes(),
        valorDe(r, "descripcion_inmuebles_antecedentes"),
        data::setDescripcionInmueblesAntecedentes);
    completar(
        data.getDescripcionInmuebleHipoteca(),
        valorDe(r, "descripcion_inmueble_hipoteca"),
        data::setDescripcionInmuebleHipoteca);
  }

  private static String valorDe(InmuebleCanonico.Resultado r, String campo) {
    InmuebleCanonico.Valor v = r.campos().get(campo);
    return v == null ? null : v.valor();
  }

  private static void completar(String actual, String candidato, Consumer<String> setter) {
    if (MinutaViviendaData.isMissing(actual) && StringUtils.hasText(candidato)) {
      setter.accept(candidato);
    }
  }

  private static String montoConDecimales(String raw) {
    if (!StringUtils.hasText(raw)) {
      return raw;
    }
    try {
      return new BigDecimal(raw.trim()).setScale(2, RoundingMode.HALF_UP).toPlainString();
    } catch (NumberFormatException e) {
      return raw.trim();
    }
  }

  private MinutaDraft requireDraft(UUID caseId, UUID minutaId) {
    UUID tenantId = AuthContext.require().tenantId();
    legalCases
        .findByIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId)
        .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));

    WritingFile file =
        writingFiles
            .findByCaseIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId)
            .orElseThrow(() -> ApiException.notFound("Escrituración no encontrada."));

    return minutaDrafts
        .findById(minutaId)
        .filter(m -> tenantId.equals(m.getTenantId()))
        .filter(m -> file.getId().equals(m.getWritingFileId()))
        .orElseThrow(() -> ApiException.notFound("Minuta no encontrada."));
  }

  private MinutaViviendaData extraerDatosLegacy(UUID caseId) {
    UUID tenantId = AuthContext.require().tenantId();
    LegalCase legalCase =
        legalCases
            .findByIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId)
            .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));
    return datosBase(tenantId, caseId, legalCase, null, legalCase.getProductCode(), null);
  }

  private void persistData(MinutaDraft draft, MinutaViviendaData data) {
    draft.setPayload(json(data));
  }

  private String json(MinutaViviendaData data) {
    try {
      return objectMapper.writeValueAsString(data);
    } catch (JsonProcessingException e) {
      throw ApiException.badRequest("No se pudieron guardar los datos de la minuta.");
    }
  }

  /**
   * Capa IA + expediente del borrador. Los borradores previos a V55 no la tienen y usan el payload
   * renderizado ({@code fallback}): sus overrides ya están mezclados ahí.
   */
  private MinutaViviendaData datosExtraidos(MinutaDraft draft, MinutaViviendaData fallback) {
    if (StringUtils.hasText(draft.getDatosExtraidos())) {
      try {
        return objectMapper.readValue(draft.getDatosExtraidos(), MinutaViviendaData.class);
      } catch (IOException e) {
        LOG.warn("Datos extraídos ilegibles draft={}: {}", draft.getId(), e.getMessage());
      }
    }
    return fallback;
  }

  private MinutaViviendaData loadData(MinutaDraft draft) {
    if (draft == null || !StringUtils.hasText(draft.getPayload())) {
      return null;
    }
    try {
      return objectMapper.readValue(draft.getPayload(), MinutaViviendaData.class);
    } catch (IOException e) {
      LOG.warn("Payload de minuta ilegible draft={}: {}", draft.getId(), e.getMessage());
      return null;
    }
  }

  /**
   * Clave nueva en cada guardado ({@code {tenant}/minutas/{draftId}_{uuid}_{nombre}}): nunca
   * sobrescribe. Commit borra el .docx anterior del borrador; rollback, el nuevo.
   */
  private String persistDocx(MinutaDraft draft, String fileName, byte[] bytes) {
    String safeName =
        (fileName == null || fileName.isBlank() ? "minuta.docx" : fileName)
            .replaceAll("[^a-zA-Z0-9._-]", "_");
    String clave =
        draft.getTenantId() + "/minutas/" + draft.getId() + "_" + UUID.randomUUID() + "_" + safeName;
    archivos.guardar(clave, new ByteArrayInputStream(bytes), bytes.length, MIME_DOCX);
    archivos.sustituirAlTerminar(clave, draft.getStoragePath());
    return clave;
  }

  private String findOcrConsolidated(LegalCase legalCase, String sessionIdHint) {
    List<String> candidates = new ArrayList<>();
    if (StringUtils.hasText(sessionIdHint)) {
      candidates.add(sessionIdHint.trim());
    }
    if (StringUtils.hasText(legalCase.getCode())) {
      candidates.add(legalCase.getCode().trim());
    }
    candidates.add(legalCase.getId().toString());

    for (String id : candidates) {
      String cached = ocrCache.getConsolidated(id);
      List<OcrFileResult> results = ocrCache.listResults(id);
      if (cached == null && (results == null || results.isEmpty())) {
        continue;
      }
      if (!StringUtils.hasText(cached) && results != null && !results.isEmpty()) {
        cached = ValidacionIaService.rebuildConsolidado(results);
      }
      if (StringUtils.hasText(cached)) {
        return cached;
      }
    }
    return null;
  }
}
