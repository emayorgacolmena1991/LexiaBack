package com.lexia.api.modules.expedientes.escrituracion.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService.Resolucion;
import com.lexia.api.modules.expedientes.caso.LegalCase;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.expedientes.documentos.DocumentoTextoOcr;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorrador;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorradorStore;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.TipoPermitidoDTO;
import com.lexia.api.modules.expedientes.documentos.DocumentoTextoOcrRepository;
import com.lexia.api.modules.expedientes.documentos.ExtractedData;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.IaAnalysisDtos.AnalysisRequestDTO;
import com.lexia.api.modules.ia.llm.ExpedienteCompletoLlmService;
import com.lexia.api.modules.ia.llm.ExpedienteCompletoLlmService.Ejecucion;
import com.lexia.api.modules.ia.llm.AnalisisDocumentoService.ExtraccionExpedienteCompleto;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DatosExtraidos;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Dictamen;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Inmueble;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Observacion;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Persona;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DocumentoExtraido;
import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore;
import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore.DocumentoExtraidoDTO;
import com.lexia.api.modules.ia.ocr.OcrExpedienteTexto;
import com.lexia.api.modules.ia.ocr.OcrExpedienteTexto.DocOcr;
import com.lexia.api.modules.ia.ocr.OcrSessionCacheService;
import com.lexia.api.modules.identity.AuthorizationService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Una llamada LLM por expediente: OCR Azure ya guardado → texto {@code <documento id>} → LLM.
 * La misma respuesta alimenta el cotejo ({@code extracted_data} grupo documento), los datos
 * consolidados y el dictamen ({@code title_study}). Sin unir PDFs.
 */
@Service
public class IaAnalysisService {

  private static final Logger LOG = LoggerFactory.getLogger(IaAnalysisService.class);
  private static final Set<String> GRUPOS = Set.of("comprador", "vendedor", "inmueble");
  private static final String ID_CONSOLIDADO = "consolidado";
  /** Líneas que la IA debe emitir en resumen para dar de baja una obs en regularización. */
  private static final Pattern RESUELTA_LINE =
      Pattern.compile("(?im)^\\s*\\[RESUELTA]\\s*([^:\\n]+?)\\s*(?::\\s*(.*))?$");

  private final LegalCaseRepository legalCases;
  private final ExpedienteBorradorStore borradores;
  private final WritingFileRepository writingFiles;
  private final TitleStudyRepository titleStudies;
  private final TitleObservationRepository titleObservations;
  private final ExtractedDataRepository extractedData;
  private final DocumentoTextoOcrRepository documentoTextoOcr;
  private final OcrSessionCacheService ocrCache;
  private final ObservacionesPorDocumento observacionesPorDocumento;
  private final ExpedienteCompletoLlmService llm;
  private final DocumentosExtraidosStore documentos;
  private final AuthorizationService authorization;
  private final ObjectMapper objectMapper;
  /** Opcional (setter): crea los comparecientes desde las listas del consolidado. */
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

  /** Setter: requisitos del producto para armar el contexto del prompt. */
  private com.lexia.api.modules.expedientes.requisitos.RequisitosService requisitosService;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  void setRequisitosService(
      com.lexia.api.modules.expedientes.requisitos.RequisitosService requisitosService) {
    this.requisitosService = requisitosService;
  }

  /** Setter: controles deterministas (reglas JAVA/MIXTA) tras el cotejo; null en tests sin Spring. */
  private com.lexia.api.modules.ia.llm.ControlesCotejoJava controlesJava;

  @org.springframework.beans.factory.annotation.Autowired(required = false)
  void setControlesJava(com.lexia.api.modules.ia.llm.ControlesCotejoJava controlesJava) {
    this.controlesJava = controlesJava;
  }

  public IaAnalysisService(
      LegalCaseRepository legalCases,
      ExpedienteBorradorStore borradores,
      WritingFileRepository writingFiles,
      TitleStudyRepository titleStudies,
      TitleObservationRepository titleObservations,
      ExtractedDataRepository extractedData,
      DocumentoTextoOcrRepository documentoTextoOcr,
      OcrSessionCacheService ocrCache,
      ExpedienteCompletoLlmService llm,
      DocumentosExtraidosStore documentos,
      AuthorizationService authorization,
      ObjectMapper objectMapper,
      ObservacionesPorDocumento observacionesPorDocumento) {
    this.observacionesPorDocumento = observacionesPorDocumento;
    this.legalCases = legalCases;
    this.borradores = borradores;
    this.writingFiles = writingFiles;
    this.titleStudies = titleStudies;
    this.titleObservations = titleObservations;
    this.extractedData = extractedData;
    this.documentoTextoOcr = documentoTextoOcr;
    this.ocrCache = ocrCache;
    this.llm = llm;
    this.documentos = documentos;
    this.authorization = authorization;
    this.objectMapper = objectMapper;
  }

  @Transactional
  public ProcesarExpedienteCompletoResult analizarExpedienteConPromptProducto(
      UUID expedienteId, AnalysisRequestDTO request) {
    authorization.requirePermission("expedientes:caso:escribir");
    UUID tenantId = AuthContext.require().tenantId();

    ExpedienteBorrador borrador = borradores.find(expedienteId, tenantId).orElse(null);
    LegalCase legalCase = null;
    if (borrador != null) {
      LOG.info("analizar-ia usa borrador id={} tenant={}", expedienteId, tenantId);
    } else {
      legalCase =
          legalCases
              .findByIdAndTenantIdAndDeletedAtIsNull(expedienteId, tenantId)
              .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));
    }

    WritingFile writingFile =
        legalCase == null
            ? null
            : writingFiles
                .findByCaseIdAndTenantIdAndDeletedAtIsNull(expedienteId, tenantId)
                .orElse(null);

    String productCode =
        legalCase != null ? resolveProductCode(legalCase, writingFile) : text(borrador.getProductCode());
    if (!StringUtils.hasText(productCode)) {
      throw ApiException.badRequest("El expediente no tiene un producto asignado.");
    }

    boolean force = request != null && Boolean.TRUE.equals(request.forceReanalysis());
    boolean enRegularizacion = writingFile != null && writingFile.isFlagBloqueoReenvio();
    // Bloqueo solo sin force: en regularización se permite reanalizar a mano tras re-cargar docs.
    if (enRegularizacion && !force) {
      ProcesarExpedienteCompletoResult cached =
          loadCached(expedienteId, tenantId, writingFile, productCode);
      if (cached != null) {
        return cached;
      }
      throw new ApiException(
          org.springframework.http.HttpStatus.CONFLICT,
          "REGULARIZACION_BLOQUEADA",
          "El expediente está en regularización. Usa reanálisis forzado tras re-cargar documentos.");
    }

    if (!force && borrador != null) {
      ProcesarExpedienteCompletoResult cachedDraft = readDraftStudy(borrador);
      if (cachedDraft != null) {
        return cachedDraft;
      }
    }
    if (!force && writingFile != null) {
      ProcesarExpedienteCompletoResult cached =
          loadCached(expedienteId, tenantId, writingFile, productCode);
      if (cached != null) {
        return cached;
      }
    }

    String canton = legalCase != null ? resolveCanton(writingFile) : cantonOf(borrador);
    List<ObservacionesCotejo.Entrada> pendientesPrevias =
        enRegularizacion && force
            ? pendientesDeWriting(writingFile, tenantId)
            : List.of();
    boolean persistido = legalCase != null;
    String ocrText =
        force
            ? ocrParaReanalisis(expedienteId, persistido, request)
            : loadOcrMarcado(expedienteId, persistido, request);
    // Documentos OTRO: la IA los recibe con la descripción del usuario como tipo.
    ocrText =
        OcrExpedienteTexto.conDescripcionesOtro(
            ocrText, observacionesPorDocumento.descripcionesOtro(expedienteId.toString()));
    List<DocOcr> reemplazados =
        documentosReemplazados(ocrText, request == null ? List.of() : request.documentosReemplazados());
    if (!pendientesPrevias.isEmpty() || !reemplazados.isEmpty()) {
      ocrText = ocrText + contextoRegularizacion(pendientesPrevias, reemplazados);
    }
    List<TipoPermitidoDTO> tiposProducto = observacionesPorDocumento.tiposDelProducto(expedienteId.toString());
    ocrText = ocrText + contextoTipos(tiposProducto);
    String contextoExpediente =
        buildContextoExpediente(
            tenantId, expedienteId, legalCase != null, borrador, productCode, canton);
    java.util.Set<String> condiciones = condicionesDelCaso(tenantId, expedienteId, legalCase != null);
    Ejecucion ejecucion =
        llm.ejecutar(tenantId, ocrText, productCode, canton, contextoExpediente, condiciones);
    ExtraccionExpedienteCompleto ext = ejecucion.extraccion();
    if (ext == null || ext.payload() == null || "ERROR".equals(ext.estado())) {
      throw new ApiException(
          org.springframework.http.HttpStatus.BAD_GATEWAY,
          "LLM_FAILED",
          ext != null && StringUtils.hasText(ext.motivo())
              ? ext.motivo()
              : "No se obtuvo resultado de análisis IA.");
    }

    sincronizarComparecientes(expedienteId, ext.payload().datosExtraidos());
    List<DocOcr> cabeceras = OcrExpedienteTexto.cabeceras(ocrText);
    List<DocumentoExtraido> extraidosLlm = ext.payload().documentosExtraidos();
    List<DocumentoExtraidoDTO> documentosExtraidos =
        legalCase == null
            ? documentos.proyectar(extraidosLlm, cabeceras)
            : documentos.guardar(tenantId, expedienteId, extraidosLlm, cabeceras);
    List<RequisitoAplicable> faltan =
        faltantesObligatorios(
            tenantId, expedienteId, legalCase != null, productCode, canton,
            ext.payload().documentosExtraidos(), cabeceras, ocrText);
    Map<String, String> ids =
        legalCase != null ? identificacionesDelExpediente(tenantId, expedienteId) : Map.of();
    // Fase 3: evidencia que no está en el OCR de su documento se guarda marcada para revisión.
    Dictamen dictamen =
        CotejoPostProceso.aplicar(
                tenantId,
                ext.payload().dictamen(),
                ocrText,
                controlesJava == null
                    ? List.of()
                    : controlesJava.evaluar(
                        tenantId, productCode, canton, condiciones, ext.payload().documentosExtraidos()),
                faltan,
                evidenciasPersona(faltan, ids, ext.payload().documentosExtraidos()))
            .dictamen();
    if (!pendientesPrevias.isEmpty()) {
      dictamen = fusionarDictamenRegularizacion(pendientesPrevias, dictamen);
    }
    ProcesarExpedienteCompletoResult response =
        new ProcesarExpedienteCompletoResult(
            expedienteId,
            productCode,
            ejecucion.promptKey(),
            documentosExtraidos,
            ext.payload().datosExtraidos(),
            dictamen);

    if (legalCase != null) {
      persistExtracted(tenantId, expedienteId, response.datosExtraidos());
    }
    if (writingFile != null) {
      persistStudy(tenantId, writingFile, response.dictamen());
    } else if (borrador != null) {
      persistDraftStudy(borrador, response);
    } else {
      LOG.info(
          "analizar-ia id={} sin writing_file: dictamen no persistido en title_study",
          expedienteId);
    }

    LOG.info(
        "analizar-ia id={} product={} key={} documentos={} estado={}",
        expedienteId,
        productCode,
        ejecucion.promptKey(),
        documentosExtraidos.size(),
        response.dictamen() == null ? null : response.dictamen().estado());
    return response;
  }

  private ProcesarExpedienteCompletoResult readDraftStudy(ExpedienteBorrador borrador) {
    if (borrador == null || !StringUtils.hasText(borrador.getDatosExtraidos())) {
      return null;
    }
    try {
      return objectMapper.readValue(
          borrador.getDatosExtraidos(), ProcesarExpedienteCompletoResult.class);
    } catch (JsonProcessingException e) {
      LOG.warn("analizar-ia borrador id={} datos_extraidos ilegible", borrador.getId());
      return null;
    }
  }

  private void persistDraftStudy(ExpedienteBorrador borrador, ProcesarExpedienteCompletoResult response) {
    try {
      borradores.guardarEstudio(
          borrador.getId(), borrador.getTenantId(), objectMapper.writeValueAsString(response));
    } catch (JsonProcessingException e) {
      throw ApiException.badRequest("No se pudo guardar el estudio IA del borrador.");
    }
  }

  /**
   * Promoción: el estudio IA del borrador pasa al expediente, así el caso lo lee sin volver a llamar
   * a la IA. Sin estudio en el borrador no hace nada. Sin archivo de escritura falla (no se pierde).
   */
  public void copiarEstudioDeBorrador(UUID tenantId, ExpedienteBorrador borrador, UUID caseId) {
    ProcesarExpedienteCompletoResult estudio = readDraftStudy(borrador);
    if (estudio == null || estudio.dictamen() == null) {
      return;
    }
    WritingFile writingFile =
        writingFiles
            .findByCaseIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId)
            .orElseThrow(
                () ->
                    ApiException.badRequest(
                        "El expediente promovido no tiene archivo de escritura: no se copió el estudio IA."));
    persistStudy(tenantId, writingFile, estudio.dictamen());
    LOG.info("promocion: estudio IA del borrador {} copiado al caso {}", borrador.getId(), caseId);
  }

  private ProcesarExpedienteCompletoResult loadCached(
      UUID expedienteId, UUID tenantId, WritingFile writingFile, String productCode) {
    return titleStudies
        .findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(writingFile.getId(), tenantId)
        .filter(s -> StringUtils.hasText(s.getStatus()) && !"PENDING".equalsIgnoreCase(s.getStatus()))
        .map(
            study -> {
              List<Observacion> obs = new ArrayList<>();
              for (TitleObservation row :
                  titleObservations.findByTitleStudyIdAndTenantIdOrderByCreatedAtAsc(
                      study.getId(), tenantId)) {
                obs.add(observacionDeFila(row));
              }
              return new ProcesarExpedienteCompletoResult(
                  expedienteId,
                  productCode,
                  null,
                  documentos.cargar(expedienteId, tenantId),
                  loadDatos(expedienteId, tenantId),
                  new Dictamen(study.getStatus(), study.getSummary(), obs, study.getValidaciones()));
            })
        .orElse(null);
  }

  private DatosExtraidos loadDatos(UUID expedienteId, UUID tenantId) {
    Map<String, String> values = new LinkedHashMap<>();
    for (ExtractedData row :
        extractedData.findByCaseIdAndTenantIdOrderByFieldLabelAsc(expedienteId, tenantId)) {
      if (row.getFieldLabel() != null) {
        values.put(row.getFieldLabel(), row.getFieldValue());
      }
    }
    if (values.isEmpty()) {
      return new DatosExtraidos(null, null, null);
    }
    return new DatosExtraidos(
        new Persona(
            values.get("comprador.nombres"),
            values.get("comprador.cedula"),
            values.get("comprador.estadoCivil")),
        new Persona(
            values.get("vendedor.nombres"),
            values.get("vendedor.cedula"),
            values.get("vendedor.estadoCivil")),
        new Inmueble(
            values.get("inmueble.claveCatastral"),
            values.get("inmueble.linderos"),
            parseDouble(values.get("inmueble.avaluo"))));
  }

  private void persistExtracted(UUID tenantId, UUID caseId, DatosExtraidos datos) {
    extractedData.deleteByCaseIdAndTenantIdAndFieldGroupIn(caseId, tenantId, GRUPOS);
    if (datos == null) {
      return;
    }
    savePersona(tenantId, caseId, "comprador", datos.comprador());
    savePersona(tenantId, caseId, "vendedor", datos.vendedor());
    Inmueble inmueble = datos.inmueble();
    if (inmueble == null) {
      return;
    }
    saveCampo(tenantId, caseId, "inmueble", "claveCatastral", inmueble.claveCatastral());
    saveCampo(tenantId, caseId, "inmueble", "linderos", inmueble.linderos());
    if (inmueble.avaluo() != null) {
      saveCampo(tenantId, caseId, "inmueble", "avaluo", inmueble.avaluo().toString());
    }
  }

  private void savePersona(UUID tenantId, UUID caseId, String grupo, Persona persona) {
    if (persona == null) {
      return;
    }
    saveCampo(tenantId, caseId, grupo, "nombres", persona.nombres());
    saveCampo(tenantId, caseId, grupo, "cedula", persona.cedula());
    saveCampo(tenantId, caseId, grupo, "estadoCivil", persona.estadoCivil());
  }

  private void saveCampo(
      UUID tenantId, UUID caseId, String grupo, String campo, String valor) {
    if (!StringUtils.hasText(valor)) {
      return;
    }
    extractedData.save(
        ExtractedData.create(tenantId, caseId, grupo + "." + campo, valor.trim(), grupo));
  }

  /**
   * Faltantes que la IA no debe persistir: código reservado {@code DOCUMENTO_DEL_TRAMITE} y minutas/mutuo
   * que elabora el estudio. La minuta de tercero sí la sube el abogado: se conserva. Solo por tipo.
   */
  static boolean esDelTramite(Observacion item) {
    return esDelTramiteTipo(item.tipoDocumentoFaltante());
  }

  public static boolean esDelTramiteTipo(String tipoFaltante) {
    if (!StringUtils.hasText(tipoFaltante)) {
      return false;
    }
    String tipo = tipoFaltante.trim().toUpperCase(Locale.ROOT);
    // La minuta de tercero la aporta la compañía: su falta sí es observación válida.
    if (tipo.equals("MINUTA_COMPRAVENTA_TERCERO")) {
      return false;
    }
    return tipo.equals("DOCUMENTO_DEL_TRAMITE")
        || tipo.equals("MINUTA")
        || tipo.equals("MINUTA_COMPRAVENTA")
        || tipo.startsWith("MINUTA_")
        || tipo.equals("CONTRATO_MUTUO");
  }

  private void persistStudy(UUID tenantId, WritingFile writingFile, Dictamen dictamen) {
    TitleStudy study =
        titleStudies
            .findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(
                writingFile.getId(), tenantId)
            .orElseGet(() -> titleStudies.save(TitleStudy.create(tenantId, writingFile.getId())));
    String estado = dictamen == null || !StringUtils.hasText(dictamen.estado())
        ? "WITH_OBSERVATIONS"
        : dictamen.estado().trim();
    String resumen = dictamen == null ? "" : dictamen.resumen();
    study.applyResult(estado, resumen);
    // Lo correcto se guarda aparte: nunca es observación ni llega a E3.
    study.registrarValidaciones(dictamen == null ? List.of() : dictamen.validaciones());
    titleStudies.save(study);
    List<ObservacionesCotejo.Entrada> entradas = new java.util.ArrayList<>();
    if (dictamen != null && dictamen.observaciones() != null) {
      for (Observacion item : dictamen.observaciones()) {
        if (item == null || !StringUtils.hasText(item.mensaje())) {
          continue;
        }
        if (esDelTramite(item)) {
          LOG.info("analisis-ia: faltante descartado por ser del trámite codigo={}", item.codigo());
          continue;
        }
        entradas.add(
            new ObservacionesCotejo.Entrada(
                item.codigo(),
                item.severidad(),
                item.mensaje(),
                item.documentoId(),
                item.documentosRelacionados(),
                item.tipoDocumentoFaltante(),
                item.regla(),
                item.evidencia(),
                item.confianza(),
                item.revisar()));
      }
    }
    Set<String> tipos = new LinkedHashSet<>();
    for (TipoPermitidoDTO tipo : observacionesPorDocumento.tiposDelProducto(writingFile.getCaseId().toString())) {
      if (tipo != null && StringUtils.hasText(tipo.codigo())) {
        tipos.add(tipo.codigo().trim());
      }
    }
    ObservacionesCotejo.reemplazar(
        titleObservations,
        tenantId,
        study.getId(),
        entradas,
        observacionesPorDocumento.documentosDelExpediente(writingFile.getCaseId(), tenantId),
        tipos);
  }

  /** Reanálisis: OCR por archivo/sesión si existe; si no, consolidado del worker. */
  private String ocrParaReanalisis(UUID expedienteId, boolean persistido, AnalysisRequestDTO request) {
    try {
      return loadOcrMarcado(expedienteId, persistido, request);
    } catch (ApiException ignored) {
      return ocrConsolidado(expedienteId);
    }
  }

  /** Reanálisis: solo el consolidado ya guardado por el worker. */
  private String ocrConsolidado(UUID expedienteId) {
    String texto =
        documentoTextoOcr
            .findByIdExpedienteAndIdDocumento(expedienteId.toString(), "consolidado")
            .map(DocumentoTextoOcr::getTextoOcr)
            .orElse("");
    if (!StringUtils.hasText(texto)) {
      throw ApiException.badRequest("Sin texto consolidado en documento_texto_ocr.");
    }
    LOG.info("analizar-ia OCR consolidado caseId={} chars={}", expedienteId, texto.length());
    return OcrExpedienteTexto.envolverPlano(texto);
  }

  private List<ObservacionesCotejo.Entrada> pendientesDeWriting(WritingFile writingFile, UUID tenantId) {
    return titleStudies
        .findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(writingFile.getId(), tenantId)
        .map(study -> ObservacionesCotejo.pendientes(titleObservations, tenantId, study.getId()))
        .orElse(List.of())
        .stream()
        .map(
            item ->
                new ObservacionesCotejo.Entrada(
                    item.code(),
                    item.severidad(),
                    item.mensaje(),
                    item.documentoId() == null ? null : item.documentoId().toString(),
                    item.documentosRelacionados().stream()
                        .map(rel -> rel.documentId().toString())
                        .toList(),
                    item.tipoDocumentoFaltante()))
        .toList();
  }

  /**
   * Documentos que el cliente marca como reemplazados y que sí están en el OCR enviado. Un id que no
   * está en el texto no se nombra al LLM: puede ser de otro expediente o de un documento eliminado.
   */
  static List<DocOcr> documentosReemplazados(String ocrText, List<String> ids) {
    if (ids == null || ids.isEmpty()) {
      return List.of();
    }
    Set<String> pedidos = new LinkedHashSet<>();
    ids.stream().filter(StringUtils::hasText).map(String::trim).forEach(pedidos::add);
    List<DocOcr> presentes =
        OcrExpedienteTexto.cabeceras(ocrText).stream()
            .filter(doc -> doc.id() != null && pedidos.contains(doc.id()))
            .toList();
    if (presentes.size() < pedidos.size()) {
      LOG.warn(
          "analizar-ia: {} de {} documentosReemplazados no están en el OCR enviado; se ignoran",
          pedidos.size() - presentes.size(),
          pedidos.size());
    }
    return presentes;
  }

  /**
   * Catálogo del producto para {@code tipoDocumentoFaltante}. Sin etiquetas {@code <documento>}:
   * no se confunde con el OCR al leer las cabeceras.
   */
  static String contextoTipos(List<TipoPermitidoDTO> tipos) {
    if (tipos == null || tipos.isEmpty()) {
      return "";
    }
    StringBuilder sb = new StringBuilder("\n\n<tipos_documento>\n");
    for (TipoPermitidoDTO tipo : tipos) {
      if (tipo == null || !StringUtils.hasText(tipo.codigo())) {
        continue;
      }
      sb.append("- ").append(plano(tipo.codigo()));
      if (StringUtils.hasText(tipo.nombre())) {
        sb.append(": ").append(plano(tipo.nombre()));
      }
      sb.append('\n');
    }
    return sb.append("</tipos_documento>\n").toString();
  }

  /**
   * Inyecta las observaciones abiertas para que el LLM las evalúe una a una. Subir un PDF no
   * implica resolución: debe confirmar con {@code [RESUELTA] codigo} en el resumen. Si hubo
   * documentos reemplazados, los nombra y pide reevaluar sus observaciones con el texto nuevo.
   */
  static String contextoRegularizacion(
      List<ObservacionesCotejo.Entrada> pendientes, List<DocOcr> reemplazados) {
    StringBuilder sb = new StringBuilder();
    sb.append("\n\n<regularizacion_pendiente>\n");
    if (!reemplazados.isEmpty()) {
      sb.append(
          """
          Documentos REEMPLAZADOS desde el último análisis. Su texto en <expediente_ocr> ya es el de
          la versión nueva; la anterior ya no existe. Reevalúa toda observación que se apoyaba en
          ellos usando solo su texto nuevo, y no repitas hallazgos de la versión anterior.
          """);
      for (DocOcr doc : reemplazados) {
        sb.append("- id=\"").append(plano(doc.id())).append('"');
        if (StringUtils.hasText(doc.tipo())) {
          sb.append(" tipo=\"").append(plano(doc.tipo())).append('"');
        }
        if (StringUtils.hasText(doc.nombre())) {
          sb.append(" nombre=\"").append(plano(doc.nombre())).append('"');
        }
        sb.append('\n');
      }
    }
    if (pendientes.isEmpty()) {
      sb.append("</regularizacion_pendiente>\n");
      return sb.toString();
    }
    sb.append(
        """
        El expediente está en regularización. Evalúa CADA observación abierta con la evidencia OCR.
        Reglas:
        - Si SIGUE abierta: inclúyela en dictamen.observaciones con el MISMO codigo.
        - Si la evidencia la RESUELVE: NO la listes en observaciones y añade en dictamen.resumen una línea:
          [RESUELTA] CODIGO: motivo breve
        - Subir un archivo NO implica que esté resuelta. Si el documento no aporta a esa observación, manténla.
        Ítems abiertos:
        """);
    int i = 1;
    for (ObservacionesCotejo.Entrada e : pendientes) {
      String code = StringUtils.hasText(e.code()) ? e.code().trim() : "OBS";
      String sev = StringUtils.hasText(e.severidad()) ? e.severidad().trim() : "MEDIUM";
      sb.append(i++)
          .append(". [")
          .append(sev)
          .append("] ")
          .append(code);
      if (StringUtils.hasText(e.documentoId())) {
        sb.append(" (documento id=\"").append(plano(e.documentoId())).append("\")");
      }
      sb.append(": ")
          .append(e.mensaje() == null ? "" : e.mensaje().trim())
          .append('\n');
    }
    sb.append("</regularizacion_pendiente>\n");
    return sb.toString();
  }

  /** Nombres del usuario dentro de un atributo del prompt: sin comillas, saltos ni etiquetas. */
  private static String plano(String value) {
    return value.replaceAll("[\"<>\\r\\n]", " ").trim();
  }

  /**
   * Conserva observaciones previas si la IA las omitió sin marcar {@code [RESUELTA]}. Evita que un
   * APPROVED vacío (o un PDF irrelevante) borre la lista abierta.
   */
  private static Dictamen fusionarDictamenRegularizacion(
      List<ObservacionesCotejo.Entrada> previas, Dictamen dictamen) {
    List<Observacion> fromIa =
        dictamen == null || dictamen.observaciones() == null
            ? List.of()
            : dictamen.observaciones();
    Set<String> resueltas = parseResueltas(dictamen == null ? null : dictamen.resumen());
    Set<String> keysIa = new LinkedHashSet<>();
    Set<String> codesIa = new LinkedHashSet<>();
    List<Observacion> merged = new ArrayList<>();
    for (Observacion item : fromIa) {
      if (item == null || !StringUtils.hasText(item.mensaje())) {
        continue;
      }
      String code = StringUtils.hasText(item.codigo()) ? item.codigo().trim() : "OBS";
      keysIa.add(ObservacionesCotejo.clave(item.documentoId(), code, item.mensaje()));
      codesIa.add(code.toUpperCase(Locale.ROOT));
      merged.add(item);
    }
    for (ObservacionesCotejo.Entrada prev : previas) {
      if (prev == null || !StringUtils.hasText(prev.mensaje())) {
        continue;
      }
      String code = StringUtils.hasText(prev.code()) ? prev.code().trim() : "OBS";
      String key = ObservacionesCotejo.clave(prev.documentoId(), code, prev.mensaje());
      String codeUp = code.toUpperCase(Locale.ROOT);
      if (keysIa.contains(key) || codesIa.contains(codeUp)) {
        continue;
      }
      if (resueltas.contains(codeUp) || resueltas.contains(key)) {
        continue;
      }
      // Sin confirmación explícita: sigue pendiente.
      merged.add(aObservacion(code, prev));
    }
    String estado =
        dictamen == null || !StringUtils.hasText(dictamen.estado())
            ? "WITH_OBSERVATIONS"
            : dictamen.estado().trim();
    if (!merged.isEmpty() && "APPROVED".equalsIgnoreCase(estado)) {
      estado = "WITH_OBSERVATIONS";
    }
    if (merged.isEmpty() && resueltas.isEmpty() && !previas.isEmpty()) {
      // APPROVED vacío sin [RESUELTA]: no confiar — reponer todas.
      for (ObservacionesCotejo.Entrada prev : previas) {
        if (prev != null && StringUtils.hasText(prev.mensaje())) {
          merged.add(
              aObservacion(StringUtils.hasText(prev.code()) ? prev.code() : "OBS", prev));
        }
      }
      estado = "WITH_OBSERVATIONS";
    }
    String resumen = dictamen == null ? "" : dictamen.resumen();
    return new Dictamen(
        estado, resumen, List.copyOf(merged), dictamen == null ? List.of() : dictamen.validaciones());
  }

  private static Observacion aObservacion(String code, ObservacionesCotejo.Entrada prev) {
    return new Observacion(
        code,
        prev.severidad(),
        prev.mensaje(),
        prev.documentoId(),
        prev.documentosRelacionados(),
        prev.tipoDocumentoFaltante());
  }

  private static Set<String> parseResueltas(String resumen) {
    Set<String> out = new LinkedHashSet<>();
    if (!StringUtils.hasText(resumen)) {
      return out;
    }
    Matcher m = RESUELTA_LINE.matcher(resumen);
    while (m.find()) {
      String code = m.group(1) == null ? "" : m.group(1).trim();
      if (StringUtils.hasText(code)) {
        out.add(code.toUpperCase(Locale.ROOT));
      }
    }
    return out;
  }

  /**
   * Comparecientes desde las listas del consolidado. Si falla se registra y el análisis sigue: el
   * abogado puede cargarlos a mano en la ficha.
   */
  private void sincronizarComparecientes(UUID expedienteId, DatosExtraidos datos) {
    if (comparecientes == null) {
      return;
    }
    var service = comparecientes.getIfAvailable();
    if (service == null) {
      return;
    }
    try {
      service.sincronizarDesdeIa(expedienteId.toString(), datos);
    } catch (RuntimeException e) {
      LOG.warn(
          "analizar-ia: comparecientes no sincronizados caseId={} causa={}",
          expedienteId,
          e.getClass().getSimpleName());
    }
  }

  /**
   * OCR marcado por documento tal como lo recibe la IA (con la descripción de los OTRO como tipo).
   * Para llamadas auxiliares (p. ej. condiciones del caso). Lanza 400 si aún no hay OCR.
   */
  public String textoOcrParaIa(UUID expedienteId, boolean persistido) {
    String marcado = loadOcrMarcado(expedienteId, persistido, null);
    return OcrExpedienteTexto.conDescripcionesOtro(
        marcado, observacionesPorDocumento.descripcionesOtro(expedienteId.toString()));
  }

  /**
   * OCR por archivo (caché de sesión o {@code documento_texto_ocr}). No une binarios.
   *
   * <p>Expediente persistido: solo su {@code caseId}, nunca el {@code sessionId} de un borrador
   * (sus filas {@code DOC-xxxx} ya se copiaron al caso con el id del {@code LegalDocument}). Primero
   * la BD, que tiene todos los documentos; la caché del caso puede tener solo los subidos desde el
   * último reinicio. Borrador: caché de sesión y luego BD, como siempre.
   */
  String loadOcrMarcado(UUID expedienteId, boolean persistido, AnalysisRequestDTO request) {
    List<String> candidates = new ArrayList<>();
    if (!persistido && request != null && StringUtils.hasText(request.sessionId())) {
      candidates.add(request.sessionId().trim());
    }
    candidates.add(expedienteId.toString());
    if (persistido) {
      // Caso promovido: también sus documentos del borrador de origen (no se copiaron al caso).
      borradores
          .findByPromotedCaseId(expedienteId, AuthContext.require().tenantId())
          .ifPresent(origen -> candidates.add(origen.getId().toString()));
    }

    String marcado;
    if (persistido) {
      marcado = ocrDeVarios(candidates);
      if (!StringUtils.hasText(marcado)) {
        marcado = OcrExpedienteTexto.paraClaude(ocrCache, candidates);
      }
    } else {
      marcado = OcrExpedienteTexto.paraClaude(ocrCache, candidates);
      if (!StringUtils.hasText(marcado)) {
        marcado = ocrDesdeDb(candidates);
      }
    }
    if (!StringUtils.hasText(marcado)) {
      throw ApiException.badRequest(
          "Sin texto OCR para analizar. Ejecuta Azure OCR por archivo antes del estudio IA."
              + " sessionHint="
              + (request != null ? request.sessionId() : null)
              + " case="
              + expedienteId);
    }
    LOG.info("analizar-ia OCR caseId={} chars={}", expedienteId, marcado.length());
    return marcado;
  }

  /**
   * Documentos de varios expedientes (caso y su borrador de origen) en un solo texto. Un mismo texto
   * OCR no se repite aunque esté en ambos. "consolidado" solo si no hay ningún documento por archivo.
   */
  private String ocrDeVarios(List<String> ids) {
    List<DocOcr> docs = new ArrayList<>();
    DocOcr consolidado = null;
    Set<String> textos = new java.util.HashSet<>();
    for (String id : ids) {
      if (!StringUtils.hasText(id)) {
        continue;
      }
      for (DocumentoTextoOcr row : documentoTextoOcr.findByIdExpedienteOrderByCreatedAtAsc(id)) {
        if (row == null || !StringUtils.hasText(row.getTextoOcr())) {
          continue;
        }
        DocOcr doc = new DocOcr(row.getIdDocumento(), row.getTipoDocumento(), null, row.getTextoOcr());
        if (ID_CONSOLIDADO.equals(row.getIdDocumento())) {
          consolidado = consolidado == null ? doc : consolidado;
        } else if (textos.add(row.getTextoOcr().trim())) {
          docs.add(doc);
        }
      }
    }
    if (docs.isEmpty() && consolidado != null) {
      docs.add(consolidado);
    }
    return OcrExpedienteTexto.documentos(docs);
  }

  private String ocrDesdeDb(List<String> ids) {
    for (String id : ids) {
      if (!StringUtils.hasText(id)) {
        continue;
      }
      List<DocumentoTextoOcr> rows = documentoTextoOcr.findByIdExpedienteOrderByCreatedAtAsc(id);
      if (rows == null || rows.isEmpty()) {
        continue;
      }
      // "consolidado" es la unión de las filas por documento: mandar ambas duplica cada documento.
      // Solo se usa si no hay ninguna fila por documento, como en ocrConsolidado().
      List<DocOcr> docs = new ArrayList<>();
      DocOcr consolidado = null;
      for (DocumentoTextoOcr row : rows) {
        if (row == null || !StringUtils.hasText(row.getTextoOcr())) {
          continue;
        }
        DocOcr doc =
            new DocOcr(row.getIdDocumento(), row.getTipoDocumento(), null, row.getTextoOcr());
        if (ID_CONSOLIDADO.equals(row.getIdDocumento())) {
          consolidado = doc;
        } else {
          docs.add(doc);
        }
      }
      if (docs.isEmpty() && consolidado != null) {
        docs.add(consolidado);
      }
      String marcado = OcrExpedienteTexto.documentos(docs);
      if (StringUtils.hasText(marcado)) {
        return marcado;
      }
    }
    return "";
  }

  /** Observación con el cotejo guardado (regla, evidencia, documento, faltante, revisión). */
  private static Observacion observacionDeFila(TitleObservation row) {
    ObservacionesCotejo.Parsed p = ObservacionesCotejo.parse(row.getDetail());
    return new Observacion(
        p.code(),
        p.severidad(),
        p.mensaje(),
        row.getLegalDocumentId() == null ? null : row.getLegalDocumentId().toString(),
        row.getDocumentosRelacionados().stream().map(UUID::toString).toList(),
        row.getTipoDocumentoFaltante(),
        row.getRegla(),
        row.getEvidencia(),
        row.getConfianza() == null ? null : row.getConfianza().doubleValue(),
        row.isRequiereRevision(),
        null);
  }

  private static Double parseDouble(String raw) {
    if (!StringUtils.hasText(raw)) {
      return null;
    }
    try {
      return Double.valueOf(raw.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  private static String resolveProductCode(LegalCase legalCase, WritingFile writingFile) {
    if (StringUtils.hasText(legalCase.getProductCode())) {
      return legalCase.getProductCode().trim();
    }
    if (writingFile != null && StringUtils.hasText(writingFile.getProductCode())) {
      return writingFile.getProductCode().trim();
    }
    return null;
  }

  private static String text(String value) {
    return StringUtils.hasText(value) ? value.trim() : null;
  }

  /** Sin cantón: null (ya no se asume Guayaquil); el prompt y los requisitos lo avisan. */
  private static String cantonOf(ExpedienteBorrador borrador) {
    if (borrador != null && StringUtils.hasText(borrador.getCanton())) {
      return borrador.getCanton().trim();
    }
    return null;
  }

  private static String resolveCanton(WritingFile writingFile) {
    if (writingFile == null) {
      return null;
    }
    if (StringUtils.hasText(writingFile.getCanton())) {
      return writingFile.getCanton().trim();
    }
    if (StringUtils.hasText(writingFile.getMunicipality())) {
      return writingFile.getMunicipality().trim();
    }
    return null;
  }

  /** Condiciones confirmadas del caso persistido; el borrador no tiene (no hay expedienteId). */
  private java.util.Set<String> condicionesDelCaso(UUID tenantId, UUID expedienteId, boolean persistido) {
    if (!persistido || requisitosService == null) {
      return java.util.Set.of();
    }
    return requisitosService.condicionesConfirmadas(tenantId, expedienteId);
  }

  /**
   * Obligatorios del producto sin documento entre los tipos que la IA clasificó. Mismo cálculo que
   * la alerta del masivo ({@code obligatoriosSinDocumento}); excluye minutas y mutuo del trámite.
   */
  private List<com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable>
      faltantesObligatorios(
          UUID tenantId,
          UUID expedienteId,
          boolean persistido,
          String productCode,
          String canton,
          List<DocumentoExtraido> extraidos,
          List<DocOcr> cabeceras,
          String ocrMarcado) {
    if (requisitosService == null) {
      return List.of();
    }
    var resolucion =
        requisitosService.resolverExpediente(tenantId, persistido ? expedienteId : null, productCode, canton);
    Map<String, String> identificaciones =
        persistido ? identificacionesDelExpediente(tenantId, expedienteId) : Map.of();
    Set<String> porOcr = presenciaPorOcr(ocrMarcado, identificaciones);
    return faltantes(resolucion, cabeceras, extraidos, identificaciones, porOcr).stream()
        .filter(r -> !esDelTramiteTipo(r.tipo()))
        .toList();
  }

  /** Id de compareciente → identificación (solo dígitos) de las personas del expediente. */
  private Map<String, String> identificacionesDelExpediente(UUID tenantId, UUID expedienteId) {
    var compSvc = comparecientes != null ? comparecientes.getIfAvailable() : null;
    if (compSvc == null) {
      return Map.of();
    }
    Map<String, String> out = new LinkedHashMap<>();
    for (var c : compSvc.filas(tenantId, expedienteId)) {
      String id = soloDigitos(c.getIdentificacion());
      if (id != null) {
        out.put(c.getId().toString(), id);
      }
    }
    return out;
  }

  /**
   * Obligatorios sin documento. Un requisito por persona se cumple con un documento de esa persona:
   * su numeroIdentificacion coincide con la del compareciente. Si ningún documento de ese tipo trae
   * número, cuenta el tipo presente (respuestas sin número).
   */
  static List<RequisitoAplicable> faltantes(
      Resolucion resolucion,
      List<DocOcr> cabeceras,
      List<DocumentoExtraido> extraidos,
      Map<String, String> identificaciones) {
    return faltantes(resolucion, cabeceras, extraidos, identificaciones, Set.of());
  }

  /** {@code porOcr}: claves {@code TIPO|comparecienteId} halladas por el número en el OCR. */
  static List<RequisitoAplicable> faltantes(
      Resolucion resolucion,
      List<DocOcr> cabeceras,
      List<DocumentoExtraido> extraidos,
      Map<String, String> identificaciones,
      Set<String> porOcr) {
    Set<String> globales = tiposPresentes(cabeceras, extraidos, resolucion.requisitos());
    Set<String> porPersona = personasPresentes(extraidos, identificaciones, resolucion.requisitos());
    Map<String, RequisitoAplicable> falta = new LinkedHashMap<>();
    for (RequisitoAplicable r : resolucion.requisitos()) {
      String tipo = r.tipo() == null ? null : r.tipo().trim().toUpperCase(Locale.ROOT);
      if (!r.obligatorio() || !StringUtils.hasText(tipo)) {
        continue;
      }
      boolean esPersona = r.comparecienteId() != null;
      String clave = esPersona ? tipo + "|" + r.comparecienteId() : tipo;
      boolean presente =
          esPersona
              ? porPersona.contains(clave)
                  || porOcr.contains(clave)
                  || (globales.contains(tipo) && !tieneNumero(tipo, extraidos))
              : globales.contains(tipo);
      if (!presente) {
        // Dedupe por tipo + número: dos comparecientes con el mismo número son una sola persona.
        String claveFalta = esPersona
            ? tipo + "|" + identificaciones.getOrDefault(r.comparecienteId(), r.comparecienteId())
            : tipo;
        falta.putIfAbsent(claveFalta, r);
      }
    }
    return List.copyOf(falta.values());
  }

  /** Claves {@code TIPO|comparecienteId} cubiertas por un documento con el número de esa persona. */
  static Set<String> personasPresentes(
      List<DocumentoExtraido> extraidos,
      Map<String, String> identificaciones,
      List<RequisitoAplicable> requisitos) {
    Set<String> out = new LinkedHashSet<>();
    if (extraidos == null || identificaciones == null || identificaciones.isEmpty()) {
      return out;
    }
    for (DocumentoExtraido d : extraidos) {
      Set<String> numeros = numerosDe(d);
      for (Map.Entry<String, String> persona : identificaciones.entrySet()) {
        if (!numeros.contains(persona.getValue())) {
          continue;
        }
        for (RequisitoAplicable r : requisitos) {
          if (r.tipo() != null
              && persona.getKey().equals(r.comparecienteId())
              && docMatches(r.tipo(), d)) {
            out.add(r.tipo().trim().toUpperCase(Locale.ROOT) + "|" + persona.getKey());
          }
        }
      }
    }
    return out;
  }

  private static boolean tieneNumero(String tipo, List<DocumentoExtraido> extraidos) {
    return extraidos != null
        && extraidos.stream().anyMatch(d -> !numerosDe(d).isEmpty() && docMatches(tipo, d));
  }

  /** Evidencia de cada faltante por persona: número buscado y tipos de documento que lo traen. */
  static Map<String, String> evidenciasPersona(
      List<RequisitoAplicable> faltan, Map<String, String> identificaciones, List<DocumentoExtraido> extraidos) {
    Map<String, String> out = new LinkedHashMap<>();
    for (RequisitoAplicable r : faltan) {
      if (r.comparecienteId() == null || r.tipo() == null) {
        continue;
      }
      String tipo = r.tipo().trim().toUpperCase(Locale.ROOT);
      String numero = identificaciones == null ? null : identificaciones.get(r.comparecienteId());
      String buscado =
          numero == null
              ? "el compareciente no tiene identificación registrada"
              : "número buscado " + numero;
      List<String> conNumero =
          numero == null || extraidos == null
              ? List.of()
              : extraidos.stream()
                  .filter(d -> numerosDe(d).contains(numero))
                  .map(d -> String.valueOf(d.tipoDocumento()))
                  .distinct()
                  .toList();
      out.put(
          tipo + "|" + r.comparecienteId(),
          "Falta " + tipo + " de la persona (" + buscado + "). Documentos con ese número: "
              + (conNumero.isEmpty() ? "ninguno" : String.join(", ", conNumero)) + ".");
    }
    return out;
  }

  /** Código de tipo exacto; si la respuesta es vieja (etiqueta libre), coincidencia por palabras. */
  private static boolean docMatches(String tipo, DocumentoExtraido d) {
    if (!StringUtils.hasText(d.tipoDocumento())) {
      return false;
    }
    String codigo = tipo.trim().toUpperCase(Locale.ROOT);
    return codigo.equals(d.tipoDocumento().trim().toUpperCase(Locale.ROOT))
        || coincide(codigo, palabras(d.tipoDocumento()));
  }

  /** Todas las identificaciones (10 o 13 dígitos) del campo: "A / B", "A, B", "A y B" o una sola. */
  static Set<String> numerosDe(DocumentoExtraido d) {
    Set<String> out = new LinkedHashSet<>();
    Object valor = d.datosClave().get("numeroIdentificacion");
    if (valor != null) {
      Matcher m = NUMEROS_IDENTIFICACION.matcher(String.valueOf(valor));
      while (m.find()) {
        out.add(m.group());
      }
    }
    return out;
  }

  private static final Pattern NUMEROS_IDENTIFICACION =
      Pattern.compile("(?<!\\d)\\d{10}(?:\\d{3})?(?!\\d)");
  private static final Pattern DOCUMENTO_OCR =
      Pattern.compile("<documento id=\"([^\"]*)\"(?: tipo=\"([^\"]*)\")?[^>]*>([\\s\\S]*?)</documento>");
  private static final Set<String> TIPOS_OCR_PERSONA = Set.of("CEDULA", "PAPELETA", "VOTACION");

  /**
   * Respaldo determinista de cédula y papeleta por persona: el número de identificación (con guiones
   * o espacios) aparece en el OCR de un documento sin tipo, CEDULA o PAPELETA. "CERTIFICADO DE
   * VOTACI…" cuenta como papeleta; "REPUBLICA DEL ECUADOR", "IDENTIFICACION" o "CEDULA" como cédula.
   * Un PDF puede cubrir varias personas y ambos tipos.
   */
  static Set<String> presenciaPorOcr(String ocrMarcado, Map<String, String> identificaciones) {
    Set<String> out = new LinkedHashSet<>();
    if (!StringUtils.hasText(ocrMarcado) || identificaciones == null || identificaciones.isEmpty()) {
      return out;
    }
    Matcher m = DOCUMENTO_OCR.matcher(ocrMarcado);
    while (m.find()) {
      String tipo = m.group(2) == null ? "" : m.group(2).trim().toUpperCase(Locale.ROOT);
      if (StringUtils.hasText(tipo) && !TIPOS_OCR_PERSONA.contains(tipo)) {
        continue;
      }
      String texto = sinTildes(m.group(3)).toUpperCase(Locale.ROOT);
      boolean papeleta = texto.contains("CERTIFICADO DE VOTACI");
      boolean cedula =
          texto.contains("REPUBLICA DEL ECUADOR") || texto.contains("IDENTIFICACION") || texto.contains("CEDULA");
      for (Map.Entry<String, String> persona : identificaciones.entrySet()) {
        if (!contieneNumero(texto, persona.getValue())) {
          continue;
        }
        if (papeleta) {
          out.add("PAPELETA|" + persona.getKey());
        }
        if (cedula) {
          out.add("CEDULA|" + persona.getKey());
        }
      }
    }
    return out;
  }

  /** El número aparece con separadores opcionales (espacios o guiones) entre sus dígitos. */
  static boolean contieneNumero(String texto, String numero) {
    String patron = String.join("[\\s-]*", numero.split(""));
    return Pattern.compile(patron).matcher(texto).find();
  }

  private static String sinTildes(String texto) {
    return java.text.Normalizer.normalize(texto, java.text.Normalizer.Form.NFD)
        .replaceAll("\\p{M}", "");
  }

  private static String soloDigitos(String texto) {
    if (!StringUtils.hasText(texto)) {
      return null;
    }
    String digitos = texto.replaceAll("\\D", "");
    return digitos.isEmpty() ? null : digitos;
  }

  /**
   * Tipos de requisito que cuentan como presentes: el tipo del OCR de cada documento enviado a la IA
   * (cabecera {@code tipo}) y los que la IA identificó en {@code documentosExtraidos}. Un archivo
   * combinado trae varios documentos en una sola etiqueta ("CÉDULA + HISTORIA_DOMINIO"): cada código
   * del requisito que aparece en la etiqueta cuenta como presente.
   */
  static Set<String> tiposPresentes(
      List<DocOcr> cabeceras,
      List<DocumentoExtraido> extraidos,
      List<com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable> requisitos) {
    Set<String> presentes = new LinkedHashSet<>();
    if (cabeceras != null) {
      cabeceras.stream()
          .map(DocOcr::tipo)
          .filter(StringUtils::hasText)
          .map(t -> t.trim().toUpperCase(Locale.ROOT))
          .forEach(presentes::add);
    }
    if (extraidos != null) {
      // Código de <tipos_documento> primero; la etiqueta libre solo como respaldo (respuestas viejas).
      extraidos.stream()
          .filter(d -> StringUtils.hasText(d.tipoDocumento()))
          .forEach(d -> presentes.add(d.tipoDocumento().trim().toUpperCase(Locale.ROOT)));
      for (var requisito : requisitos) {
        String codigo = requisito.tipo() == null ? null : requisito.tipo().trim().toUpperCase(Locale.ROOT);
        if (codigo != null && !presentes.contains(codigo)
            && extraidos.stream().anyMatch(d -> StringUtils.hasText(d.tipoDocumento())
                && coincide(codigo, palabras(d.tipoDocumento())))) {
          presentes.add(codigo);
        }
      }
    }
    return presentes;
  }

  /** Sinónimos de la etiqueta de la IA para un código de requisito (solo los inequívocos). */
  private static final Map<String, Set<String>> SINONIMOS_TIPO = Map.of("PAPELETA", Set.of("VOTACION"));

  /** El código cuenta si todas sus palabras están en la etiqueta, o si aparece un sinónimo. */
  static boolean coincide(String codigo, Set<String> palabras) {
    if (SINONIMOS_TIPO.getOrDefault(codigo, Set.of()).stream().anyMatch(palabras::contains)) {
      return true;
    }
    return java.util.Arrays.stream(codigo.split("_")).allMatch(palabras::contains);
  }

  /** Palabras en mayúscula sin tildes: "CÉDULA + HISTORIA_DOMINIO" → {CEDULA, HISTORIA, DOMINIO}. */
  private static Set<String> palabras(String etiqueta) {
    String sinTildes =
        java.text.Normalizer.normalize(etiqueta, java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "")
            .toUpperCase(Locale.ROOT);
    Set<String> out = new LinkedHashSet<>();
    for (String p : sinTildes.split("[^A-Z0-9]+")) {
      if (!p.isEmpty()) {
        out.add(p);
      }
    }
    return out;
  }

  private String buildContextoExpediente(
      UUID tenantId,
      UUID expedienteId,
      boolean persistido,
      ExpedienteBorrador borrador,
      String productCode,
      String canton) {
    if (requisitosService == null) {
      return "";
    }
    try {
      StringBuilder sb = new StringBuilder();
      // Borrador: sin expedienteId, así no se leen condiciones de otro registro.
      var resolucion =
          requisitosService.resolverExpediente(
              tenantId, persistido ? expedienteId : null, productCode, canton);
      var reqs = resolucion.requisitos();
      if (!reqs.isEmpty()) {
        sb.append("REQUISITOS APLICABLES:\n");
        for (var r : reqs) {
          if (!r.obligatorio()) continue;
          sb.append("- ").append(r.tipo());
          if (r.esencial()) sb.append(" [ESENCIAL]");
          if (r.maxValidityDays() > 0) {
            sb.append(" (vigencia ").append(r.maxValidityDays()).append(" días)");
          }
          if (StringUtils.hasText(r.descripcion())) sb.append(": ").append(r.descripcion());
          sb.append("\n");
        }
      }
      List<String> filas =
          persistido ? comparecientesDeExpediente(tenantId, expedienteId) : comparecientesDeBorrador(borrador);
      if (!filas.isEmpty()) {
        sb.append("COMPARECIENTES:\n");
        filas.forEach(f -> sb.append(f).append("\n"));
      }
      return sb.toString().trim();
    } catch (Exception e) {
      LOG.warn("buildContextoExpediente: {}", e.getMessage());
      return "";
    }
  }

  private List<String> comparecientesDeExpediente(UUID tenantId, UUID expedienteId) {
    var compSvc = comparecientes != null ? comparecientes.getIfAvailable() : null;
    if (compSvc == null) {
      return List.of();
    }
    List<String> out = new ArrayList<>();
    for (var c : compSvc.filas(tenantId, expedienteId)) {
      StringBuilder fila = new StringBuilder("- ").append(c.getNombres());
      if (StringUtils.hasText(c.getIdentificacion())) {
        fila.append(" (").append(c.getIdentificacion()).append(")");
      }
      if (c.getParte() != null) fila.append(" parte=").append(c.getParte());
      if (c.getRol() != null) fila.append(" rol=").append(c.getRol());
      out.add(fila.toString());
    }
    return out;
  }

  /** Partes del último estudio guardado en el borrador; vacío si aún no hubo análisis. */
  private List<String> comparecientesDeBorrador(ExpedienteBorrador borrador) {
    if (borrador == null || !StringUtils.hasText(borrador.getDatosExtraidos())) {
      return List.of();
    }
    try {
      var previo =
          objectMapper.readValue(borrador.getDatosExtraidos(), ProcesarExpedienteCompletoResult.class);
      var datos = previo.datosExtraidos();
      if (datos == null) {
        return List.of();
      }
      List<String> out = new ArrayList<>();
      for (var p : datos.compradores()) {
        out.add("- " + p.nombres() + (p.cedula() == null ? "" : " (" + p.cedula() + ")") + " parte=COMPRADOR");
      }
      for (var p : datos.vendedores()) {
        out.add("- " + p.nombres() + (p.cedula() == null ? "" : " (" + p.cedula() + ")") + " parte=VENDEDOR");
      }
      return out;
    } catch (JsonProcessingException e) {
      LOG.warn("contexto borrador id={} estudio previo ilegible", borrador.getId());
      return List.of();
    }
  }
}
