package com.lexia.api.modules.expedientes.escrituracion.secuencial;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.expedientes.caso.BorradorPromocionService;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.expedientes.documentos.ExtractedData;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import com.lexia.api.modules.expedientes.caso.CaseStageRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.EstadoEscrituracion;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.EstadoMinutaBorrador;
import com.lexia.api.modules.expedientes.escrituracion.core.MinutaDraftRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.ObservacionesPorDocumento;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleObservation;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleObservationRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleStudyRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFile;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFileRepository;
import com.lexia.api.modules.expedientes.proceso.ProcessStageDef;
import com.lexia.api.modules.expedientes.proceso.ProcessStageDefRepository;
import com.lexia.api.modules.expedientes.minutas.DatosBiessMinuta;
import com.lexia.api.modules.expedientes.minutas.DatosBiessStore;
import com.lexia.api.modules.expedientes.minutas.MinutaGenerationService;
import com.lexia.api.modules.expedientes.minutas.MinutaViviendaData;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DatosExtraidos;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Dictamen;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Inmueble;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Observacion;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Persona;
import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore;
import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore.DocumentoExtraidoDTO;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.notary.NotaryRemisionRepository;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/** Lee cotejo, captura BIESS y borrador de minuta ya persistidos. No llama al LLM. */
@Service
public class ExpedienteEstadoService {

  public record EtapaOperativa(String code, String label) {}

  private static final Pattern OBS =
      Pattern.compile("^\\[(HIGH|MEDIUM|LOW)]\\s+([^:]+):\\s*(.*)$");

  private final AuthorizationService authorization;
  private final LegalCaseRepository legalCases;
  private final WritingFileRepository writingFiles;
  private final MinutaDraftRepository minutaDrafts;
  private final TitleStudyRepository titleStudies;
  private final TitleObservationRepository titleObservations;
  private final ExtractedDataRepository extractedData;
  private final DatosBiessStore datosBiess;
  private final DocumentosExtraidosStore documentos;
  private final MinutaGenerationService minutas;
  private final CaseStageRepository caseStages;
  private final ProcessStageDefRepository stageDefs;
  private final ObservacionesPorDocumento porDocumento;
  private final NotaryRemisionRepository notaryRemisiones;
  private final BorradorPromocionService promocion;

  public ExpedienteEstadoService(
      AuthorizationService authorization,
      LegalCaseRepository legalCases,
      WritingFileRepository writingFiles,
      MinutaDraftRepository minutaDrafts,
      TitleStudyRepository titleStudies,
      TitleObservationRepository titleObservations,
      ExtractedDataRepository extractedData,
      DatosBiessStore datosBiess,
      DocumentosExtraidosStore documentos,
      MinutaGenerationService minutas,
      CaseStageRepository caseStages,
      ProcessStageDefRepository stageDefs,
      ObservacionesPorDocumento porDocumento,
      NotaryRemisionRepository notaryRemisiones,
      BorradorPromocionService promocion) {
    this.authorization = authorization;
    this.legalCases = legalCases;
    this.writingFiles = writingFiles;
    this.minutaDrafts = minutaDrafts;
    this.titleStudies = titleStudies;
    this.titleObservations = titleObservations;
    this.extractedData = extractedData;
    this.datosBiess = datosBiess;
    this.documentos = documentos;
    this.minutas = minutas;
    this.caseStages = caseStages;
    this.stageDefs = stageDefs;
    this.porDocumento = porDocumento;
    this.notaryRemisiones = notaryRemisiones;
    this.promocion = promocion;
  }

  /**
   * Etapa visible en bandeja y panel: combina etapa formal (EJD), avance real del wizard (borrador,
   * estudio) y envío a notaría. Evita que todo quede en «Recepción» si el avance formal quedó en e1.
   */
  @Transactional(readOnly = true)
  public String etiquetaEtapaOperativa(
      com.lexia.api.modules.expedientes.caso.LegalCase legalCase, UUID tenantId) {
    return etapaOperativa(legalCase, tenantId).label();
  }

  @Transactional(readOnly = true)
  public EtapaOperativa etapaOperativa(
      com.lexia.api.modules.expedientes.caso.LegalCase legalCase, UUID tenantId) {
    UUID caseId = legalCase.getId();
    if (notaryRemisiones
        .findFirstByFirmTenantIdAndFirmLegalCaseIdOrderByEmitidoEnDesc(tenantId, caseId)
        .isPresent()) {
      return new EtapaOperativa("notary", "Notaría");
    }

    ProcessStageDef stage = resolveStage(legalCase, tenantId);
    String etapaCodigo = stage == null ? "e1" : stage.getCode();
    int etapaIndex = stage == null ? 1 : Math.max(stage.getSortOrder(), 1);

    WritingFile file =
        writingFiles.findByCaseIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId).orElse(null);
    boolean hasDraft = false;
    boolean hasEstudio = false;
    if (file != null) {
      hasDraft =
          minutaDrafts
              .findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(file.getId(), tenantId)
              .isPresent();
      hasEstudio =
          titleStudies
              .findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(file.getId(), tenantId)
              .isPresent();
    }
    boolean hasProducto =
        StringUtils.hasText(legalCase.getProductCode())
            || (file != null && StringUtils.hasText(file.getProductCode()));

    int wizard =
        wizardStep(
            etapaCodigo, etapaIndex, hasDraft, hasEstudio, false, hasProducto);

    String effectiveCode =
        switch (wizard) {
          case 5 -> "e4";
          case 4 -> etapaIndex >= 3 || "e3".equalsIgnoreCase(etapaCodigo) ? "e3" : "e2";
          case 3 -> "e2";
          default -> "e1";
        };

    String label;
    if (stage != null && effectiveCode.equalsIgnoreCase(stage.getCode())) {
      label = stage.getLabel();
    } else {
      label =
          etiquetaPorCodigoEtapa(
              legalCase.getProcessDefinitionId(), tenantId, effectiveCode, stage);
    }
    return new EtapaOperativa(effectiveCode.toLowerCase(Locale.ROOT), label);
  }

  private String etiquetaPorCodigoEtapa(
      UUID processDefinitionId, UUID tenantId, String code, ProcessStageDef currentFallback) {
    if (processDefinitionId != null) {
      for (ProcessStageDef def :
          stageDefs.findByProcessDefinitionIdAndTenantIdOrderBySortOrderAsc(
              processDefinitionId, tenantId)) {
        if (code.equalsIgnoreCase(def.getCode())) {
          return def.getLabel();
        }
      }
    }
    return switch (code.toLowerCase(Locale.ROOT)) {
      case "e2" -> "Estudio de título (OCR / IA)";
      case "e3" -> "Regularización / subsanación";
      case "e4" -> "Minutas y contrato de mutuo";
      default -> currentFallback != null ? currentFallback.getLabel() : "Recepción e ingesta / producto";
    };
  }

  /** Paso del wizard para retomar el flujo al salir y volver. */
  @Transactional(readOnly = true)
  public EstadoEscrituracion estadoFlujo(String ref) {
    authorization.requirePermission("expedientes:caso:leer");
    UUID tenantId = AuthContext.require().tenantId();
    var legalCase = requireCase(ref, tenantId);
    return buildEstado(legalCase, tenantId);
  }

  @Transactional(readOnly = true)
  public EstadoEscrituracion estadoFlujo(UUID caseId) {
    authorization.requirePermission("expedientes:caso:leer");
    UUID tenantId = AuthContext.require().tenantId();
    var legalCase =
        legalCases
            .findByIdAndTenantIdAndDeletedAtIsNull(
                promocion.expedienteOficial(caseId)
                    .orElseThrow(() -> ApiException.notFound("Expediente no encontrado.")),
                tenantId)
            .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));
    return buildEstado(legalCase, tenantId);
  }

  @Transactional(readOnly = true)
  public EstadoMinutaBorrador hidratar(UUID caseId) {
    authorization.requirePermission("expedientes:caso:leer");
    UUID tenantId = AuthContext.require().tenantId();
    legalCases
        .findByIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId)
        .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));

    List<DocumentoExtraidoDTO> docs = documentos.cargar(caseId, tenantId);
    DatosExtraidos extraidos = loadDatos(caseId, tenantId);

    WritingFile file =
        writingFiles.findByCaseIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId).orElse(null);
    Dictamen dictamen = null;
    MinutaViviendaData minuta = null;
    UUID draftId = null;
    boolean hasDraft = false;
    if (file != null) {
      dictamen = loadDictamen(file.getId(), tenantId);
      var draft =
          minutaDrafts.findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(
              file.getId(), tenantId);
      if (draft.isPresent()) {
        hasDraft = true;
        draftId = draft.get().getId();
        minuta = minutas.leerDatos(draft.get());
      }
    }

    DatosBiessMinuta biess = datosBiess.cargar(caseId, tenantId);
    if (biess == null) {
      biess = minuta == null ? DatosBiessMinuta.empty() : DatosBiessMinuta.from(minuta);
    }
    return new EstadoMinutaBorrador(
        caseId, biess, extraidos, docs, dictamen, minuta, hasDraft, draftId);
  }

  private EstadoEscrituracion buildEstado(
      com.lexia.api.modules.expedientes.caso.LegalCase legalCase, UUID tenantId) {
    UUID caseId = legalCase.getId();
    ProcessStageDef stage = resolveStage(legalCase, tenantId);
    String etapaCodigo = stage == null ? null : stage.getCode();
    String etapa = stage == null ? null : stage.getLabel();
    int etapaIndex = stage == null ? 1 : Math.max(stage.getSortOrder(), 1);

    DatosExtraidos extraidos = loadDatos(caseId, tenantId);
    boolean hasDatos = hasDatos(extraidos);
    WritingFile file =
        writingFiles.findByCaseIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId).orElse(null);
    UUID escrituracionId = null;
    boolean hasDraft = false;
    boolean hasEstudio = false;
    if (file != null) {
      escrituracionId = file.getId();
      hasDraft =
          minutaDrafts
              .findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(file.getId(), tenantId)
              .isPresent();
      hasEstudio =
          titleStudies
              .findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(file.getId(), tenantId)
              .isPresent();
    }
    boolean hasProducto =
        StringUtils.hasText(legalCase.getProductCode())
            || (file != null && StringUtils.hasText(file.getProductCode()));
    DatosBiessMinuta biess = datosBiess.cargar(caseId, tenantId);
    if (biess == null) {
      biess = DatosBiessMinuta.empty();
    }
    // Reapertura: la pantalla E3 se reconstruye con las observaciones abiertas y su agrupación.
    ObservacionesPorDocumento.Agrupadas observaciones =
        porDocumento.abiertas(caseId, file == null ? null : file.getId(), tenantId);
    return new EstadoEscrituracion(
        caseId,
        legalCase.getCode(),
        mapStatus(legalCase.getStatus()),
        etapa,
        etapaCodigo,
        etapaIndex,
        wizardStep(etapaCodigo, etapaIndex, hasDraft, hasEstudio, hasDatos, hasProducto),
        escrituracionId,
        biess,
        hasDraft,
        file == null ? "PROCESO_REGULAR" : file.getEstadoRegularizacion(),
        file != null && file.isFlagBloqueoReenvio(),
        observaciones.abiertas(),
        observaciones.porDocumento(),
        observaciones.generales(),
        observaciones.faltantes());
  }

  private ProcessStageDef resolveStage(
      com.lexia.api.modules.expedientes.caso.LegalCase legalCase, UUID tenantId) {
    if (legalCase.getCurrentStageId() == null) {
      return null;
    }
    return caseStages
        .findByIdAndTenantId(legalCase.getCurrentStageId(), tenantId)
        .flatMap(stage -> stageDefs.findById(stage.getStageDefId()))
        .orElse(null);
  }

  private com.lexia.api.modules.expedientes.caso.LegalCase requireCase(String ref, UUID tenantId) {
    if (ref == null || ref.isBlank()) {
      throw ApiException.notFound("Expediente no encontrado.");
    }
    String token = ref.trim();
    try {
      UUID id = promocion.expedienteOficial(UUID.fromString(token))
          .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));
      return legalCases
          .findByIdAndTenantIdAndDeletedAtIsNull(id, tenantId)
          .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));
    } catch (IllegalArgumentException ignored) {
      return legalCases
          .findByTenantIdAndCodeIgnoreCaseAndDeletedAtIsNull(tenantId, token)
          .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));
    }
  }

  static int wizardStep(
      String stageCode,
      int etapaIndex,
      boolean hasDraft,
      boolean hasEstudio,
      boolean hasDatos,
      boolean hasProducto) {
    if (hasDraft || etapaIndex >= 4) {
      return 5;
    }
    if (hasEstudio || hasDatos || etapaIndex == 3) {
      return 4;
    }
    String code = stageCode == null ? "" : stageCode.toLowerCase(Locale.ROOT);
    if (etapaIndex == 2 || "e2".equals(code)) {
      return 3;
    }
    return hasProducto ? 2 : 1;
  }

  private static boolean hasDatos(DatosExtraidos extraidos) {
    if (extraidos == null) {
      return false;
    }
    return extraidos.comprador() != null
        || extraidos.vendedor() != null
        || extraidos.inmueble() != null;
  }

  private static String mapStatus(String status) {
    if (status == null || status.isBlank()) {
      return "En trámite";
    }
    return switch (status) {
      case "DRAFT" -> "En trámite";
      case "CLOSED" -> "Cerrado";
      case "IN_REVIEW", "REVIEW" -> "En revisión";
      case "WITH_OBSERVATION" -> "Con observación";
      case "PENDING" -> "Pendiente";
      case "EXCEPTION" -> "Con excepción";
      default -> status;
    };
  }

  private DatosExtraidos loadDatos(UUID caseId, UUID tenantId) {
    Map<String, String> values = new LinkedHashMap<>();
    for (ExtractedData row :
        extractedData.findByCaseIdAndTenantIdOrderByFieldLabelAsc(caseId, tenantId)) {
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

  private Dictamen loadDictamen(UUID writingFileId, UUID tenantId) {
    return titleStudies
        .findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(writingFileId, tenantId)
        .map(
            study -> {
              List<Observacion> obs = new ArrayList<>();
              for (TitleObservation row :
                  titleObservations.findByTitleStudyIdAndTenantIdOrderByCreatedAtAsc(
                      study.getId(), tenantId)) {
                Observacion parsed = parseObs(row.getDetail());
                obs.add(
                    new Observacion(
                        parsed.codigo(),
                        parsed.severidad(),
                        parsed.mensaje(),
                        row.getLegalDocumentId() == null
                            ? null
                            : row.getLegalDocumentId().toString(),
                        row.getDocumentosRelacionados().stream().map(UUID::toString).toList(),
                        row.getTipoDocumentoFaltante()));
              }
              return new Dictamen(study.getStatus(), study.getSummary(), obs, study.getValidaciones());
            })
        .orElse(null);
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
}
