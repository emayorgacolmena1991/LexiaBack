package com.lexia.api.modules.expedientes.escrituracion.core;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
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
import com.lexia.api.modules.expedientes.minutas.ExtraccionMinutaCache;
import com.lexia.api.modules.expedientes.minutas.InmuebleCanonico;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.CampoFuente;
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
  /** Al re-analizar se borran también los canónicos y la extracción de minuta en caché. */
  private static final Set<String> GRUPOS =
      Set.of("comprador", "vendedor", "inmueble", ExtraccionMinutaCache.GRUPO);
  private static final String ID_CONSOLIDADO = "consolidado";
  private static final Pattern OBS =
      Pattern.compile("^\\[(HIGH|MEDIUM|LOW)]\\s+([^:]+):\\s*(.*)$");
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
        buildContextoExpediente(tenantId, expedienteId, legalCase != null, productCode, canton);
    Ejecucion ejecucion = llm.ejecutar(ocrText, productCode, canton, contextoExpediente);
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
    Dictamen dictamen = ext.payload().dictamen();
    if (!pendientesPrevias.isEmpty()) {
      dictamen = fusionarDictamenRegularizacion(pendientesPrevias, dictamen);
    }
    InmuebleCanonico.Resultado canon =
        resolverInmueble(ext.payload().datosExtraidos(), documentosExtraidos);
    dictamen = conDiscrepancias(dictamen, canon.discrepancias());
    ProcesarExpedienteCompletoResult response =
        new ProcesarExpedienteCompletoResult(
            expedienteId,
            productCode,
            ejecucion.promptKey(),
            documentosExtraidos,
            ext.payload().datosExtraidos(),
            dictamen);

    if (legalCase != null) {
      persistExtracted(tenantId, expedienteId, response.datosExtraidos(), canon);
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
                obs.add(parseObs(row.getDetail()));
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
            parseDouble(values.get("inmueble.avaluo")),
            campoGuardado(values, "canton"),
            campoGuardado(values, "parroquia"),
            campoGuardado(values, "provincia"),
            campoGuardado(values, "linderoNorte"),
            campoGuardado(values, "linderoSur"),
            campoGuardado(values, "linderoEste"),
            campoGuardado(values, "linderoOeste"),
            campoGuardado(values, "superficieM2"),
            campoGuardado(values, "descripcion"),
            campoGuardado(values, "descripcionAntecedentes"),
            campoGuardado(values, "descripcionHipoteca")));
  }

  private static CampoFuente campoGuardado(Map<String, String> values, String llm) {
    String valor = values.get("inmueble." + llm);
    return StringUtils.hasText(valor)
        ? new CampoFuente(valor, values.get("inmueble." + llm + ".fuente"))
        : null;
  }

  /** Campo canónico del LLM por su nombre JSON en {@code datosConsolidados.inmueble}. */
  private static CampoFuente campoLlm(Inmueble inmueble, String llm) {
    return switch (llm) {
      case "canton" -> inmueble.canton();
      case "parroquia" -> inmueble.parroquia();
      case "provincia" -> inmueble.provincia();
      case "linderoNorte" -> inmueble.linderoNorte();
      case "linderoSur" -> inmueble.linderoSur();
      case "linderoEste" -> inmueble.linderoEste();
      case "linderoOeste" -> inmueble.linderoOeste();
      case "superficieM2" -> inmueble.superficieM2();
      case "descripcion" -> inmueble.descripcion();
      case "descripcionAntecedentes" -> inmueble.descripcionAntecedentes();
      case "descripcionHipoteca" -> inmueble.descripcionHipoteca();
      default -> null;
    };
  }

  /**
   * Inmueble canónico del expediente: el consolidado del LLM manda y los documentos lo contrastan
   * (paso 5). Las discrepancias pasan al dictamen como observaciones.
   */
  private static InmuebleCanonico.Resultado resolverInmueble(
      DatosExtraidos datos, List<DocumentoExtraidoDTO> documentos) {
    Map<String, InmuebleCanonico.Valor> consolidado = new LinkedHashMap<>();
    Inmueble inmueble = datos == null ? null : datos.inmueble();
    if (inmueble != null) {
      for (InmuebleCanonico.Campo campo : InmuebleCanonico.CAMPOS) {
        CampoFuente cf = campoLlm(inmueble, campo.llm());
        if (cf != null && StringUtils.hasText(cf.valor())) {
          consolidado.put(
              campo.clave(), new InmuebleCanonico.Valor(cf.valor(), cf.fuenteDocumentoId()));
        }
      }
    }
    List<InmuebleCanonico.Fuente> fuentes =
        documentos.stream()
            .map(
                d ->
                    new InmuebleCanonico.Fuente(
                        d.tipoDocumento(), d.documentoId(), d.datosClave()))
            .toList();
    return InmuebleCanonico.resolver(consolidado, fuentes);
  }

  /** Cada discrepancia entra al dictamen como observación; un APPROVED pasa a WITH_OBSERVATIONS. */
  private static Dictamen conDiscrepancias(
      Dictamen dictamen, List<InmuebleCanonico.Discrepancia> discrepancias) {
    if (discrepancias.isEmpty()) {
      return dictamen;
    }
    List<Observacion> obs =
        new ArrayList<>(
            dictamen == null || dictamen.observaciones() == null
                ? List.of()
                : dictamen.observaciones());
    for (InmuebleCanonico.Discrepancia d : discrepancias) {
      obs.add(
          new Observacion(
              "INMUEBLE_DISCREPANCIA", "MEDIUM", d.mensaje(), d.documentoId(), List.of(), null));
    }
    String estado =
        dictamen == null || !StringUtils.hasText(dictamen.estado())
                || "APPROVED".equalsIgnoreCase(dictamen.estado().trim())
            ? "WITH_OBSERVATIONS"
            : dictamen.estado().trim();
    return new Dictamen(
        estado,
        dictamen == null ? "" : dictamen.resumen(),
        List.copyOf(obs),
        dictamen == null ? List.of() : dictamen.validaciones());
  }

  private void persistExtracted(
      UUID tenantId, UUID caseId, DatosExtraidos datos, InmuebleCanonico.Resultado canon) {
    extractedData.deleteByCaseIdAndTenantIdAndFieldGroupIn(caseId, tenantId, GRUPOS);
    if (datos == null) {
      return;
    }
    savePersona(tenantId, caseId, "comprador", datos.comprador());
    savePersona(tenantId, caseId, "vendedor", datos.vendedor());
    Inmueble inmueble = datos.inmueble();
    if (inmueble != null) {
      saveCampo(tenantId, caseId, "inmueble", "claveCatastral", inmueble.claveCatastral());
      saveCampo(tenantId, caseId, "inmueble", "linderos", inmueble.linderos());
      if (inmueble.avaluo() != null) {
        saveCampo(tenantId, caseId, "inmueble", "avaluo", inmueble.avaluo().toString());
      }
    }
    // Paso 5: canónicos resueltos, guardados una vez por expediente con su documento fuente.
    for (InmuebleCanonico.Campo campo : InmuebleCanonico.CAMPOS) {
      InmuebleCanonico.Valor valor = canon.campos().get(campo.clave());
      if (valor != null) {
        saveCampo(tenantId, caseId, "inmueble", campo.llm(), valor.valor());
        saveCampo(tenantId, caseId, "inmueble", campo.llm() + ".fuente", valor.fuenteDocumentoId());
      }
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
    if (!StringUtils.hasText(item.tipoDocumentoFaltante())) {
      return false;
    }
    String tipo = item.tipoDocumentoFaltante().trim().toUpperCase(Locale.ROOT);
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
                item.tipoDocumentoFaltante()));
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

    String marcado;
    if (persistido) {
      marcado = ocrDesdeDb(candidates);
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

  private static Observacion parseObs(String detail) {
    String raw = detail == null ? "" : detail.trim();
    Matcher m = OBS.matcher(raw);
    if (m.matches()) {
      return new Observacion(m.group(2).trim(), m.group(1), m.group(3).trim());
    }
    return new Observacion("OBS", "MEDIUM", raw);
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

  private String buildContextoExpediente(
      UUID tenantId, UUID expedienteId, boolean persistido, String productCode, String canton) {
    if (!persistido || requisitosService == null) {
      return "";
    }
    try {
      StringBuilder sb = new StringBuilder();
      var resolucion =
          requisitosService.resolverExpediente(tenantId, expedienteId, productCode, canton);
      var reqs = resolucion.requisitos();
      if (!reqs.isEmpty()) {
        sb.append("REQUISITOS APLICABLES:\n");
        for (var r : reqs) {
          if (!r.obligatorio()) continue;
          sb.append("- ").append(r.tipo());
          if (r.esencial()) sb.append(" [ESENCIAL]");
          if (StringUtils.hasText(r.descripcion())) sb.append(": ").append(r.descripcion());
          sb.append("\n");
        }
      }
      var compSvc = comparecientes != null ? comparecientes.getIfAvailable() : null;
      if (compSvc != null) {
        List<com.lexia.api.modules.expedientes.comparecientes.Compareciente> filas =
            compSvc.filas(tenantId, expedienteId);
        if (!filas.isEmpty()) {
          sb.append("COMPARECIENTES:\n");
          for (var c : filas) {
            sb.append("- ").append(c.getNombres());
            if (StringUtils.hasText(c.getIdentificacion())) {
              sb.append(" (").append(c.getIdentificacion()).append(")");
            }
            if (c.getParte() != null) sb.append(" parte=").append(c.getParte());
            if (c.getRol() != null) sb.append(" rol=").append(c.getRol());
            sb.append("\n");
          }
        }
      }
      return sb.toString().trim();
    } catch (Exception e) {
      LOG.warn("buildContextoExpediente: {}", e.getMessage());
      return "";
    }
  }
}
