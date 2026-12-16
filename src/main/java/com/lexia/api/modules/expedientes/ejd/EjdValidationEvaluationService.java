package com.lexia.api.modules.expedientes.ejd;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import com.lexia.api.modules.expedientes.caso.CaseValidation;
import com.lexia.api.modules.expedientes.caso.CaseValidationRepository;
import com.lexia.api.modules.expedientes.caso.CaseWorkflowTypes;
import com.lexia.api.modules.expedientes.documentos.DocumentRequirement;
import com.lexia.api.modules.expedientes.documentos.DocumentRequirementRepository;
import com.lexia.api.modules.expedientes.documentos.DocumentVersion;
import com.lexia.api.modules.expedientes.documentos.DocumentVersionRepository;
import com.lexia.api.modules.expedientes.ecd.EcdDocumentReq;
import com.lexia.api.modules.expedientes.ecd.EcdDocumentReqRepository;
import com.lexia.api.modules.expedientes.documentos.ExtractedData;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import com.lexia.api.modules.expedientes.documentos.IngestionMode;
import com.lexia.api.modules.expedientes.caso.LegalCase;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleObservation;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleObservationRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleStudyRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFileRepository;
import com.lexia.api.modules.expedientes.documentos.LegalDocument;
import com.lexia.api.modules.expedientes.documentos.LegalDocumentRepository;
import com.lexia.api.modules.expedientes.reglas.LexiaRulesEngine;
import com.lexia.api.modules.expedientes.reglas.RuleDef;
import com.lexia.api.modules.expedientes.reglas.RuleDefRepository;
import com.lexia.api.modules.expedientes.proceso.ValidationDef;
import com.lexia.api.modules.expedientes.proceso.ValidationDefRepository;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService.Resolucion;
import com.lexia.api.modules.expedientes.requisitos.VigenciaDocumentoService;
import com.lexia.api.modules.expedientes.requisitos.VigenciaDocumentoService.EstadoVigencia;
import com.lexia.api.modules.expedientes.requisitos.VigenciaDocumentoService.ResultadoVigencia;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFile;
import org.springframework.beans.factory.annotation.Autowired;

@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class EjdValidationEvaluationService {

  private static final String RULE_V1 = "EJD.V1";
  private static final String RULE_V2 = "EJD.V2";
  private static final String RULE_V3 = "EJD.V3";
  private static final String RULE_V4 = "EJD.V4";
  private static final String RULE_V5 = "EJD.V5";
  private static final String RULE_V6 = "EJD.V6";

  private final ValidationDefRepository validationDefs;
  private final RuleDefRepository ruleDefs;
  private final CaseValidationRepository caseValidations;
  private final EjdOperationDocumentReqRepository operationDocumentReqs;
  private final DocumentRequirementRepository documentRequirements;
  private final EcdDocumentReqRepository ecdDocumentReqs;
  private final LegalDocumentRepository documents;
  private final DocumentVersionRepository documentVersions;
  private final ExtractedDataRepository extractedData;
  private final EjdRuleBodyParser ruleBodyParser;
  private final LexiaRulesEngine rulesEngine;
  private final WritingFileRepository writingFiles;
  private final TitleStudyRepository titleStudies;
  private final TitleObservationRepository titleObservations;
  private final RequisitosService requisitosService;
  /** Setter injection: condicional, puede ser null en tests sin auth. */
  private VigenciaDocumentoService vigenciaService;

  @Autowired
  void setVigenciaDocumentoService(ObjectProvider<VigenciaDocumentoService> provider) {
    this.vigenciaService = provider.getIfAvailable();
  }

  public EjdValidationEvaluationService(
      ValidationDefRepository validationDefs,
      RuleDefRepository ruleDefs,
      CaseValidationRepository caseValidations,
      EjdOperationDocumentReqRepository operationDocumentReqs,
      DocumentRequirementRepository documentRequirements,
      EcdDocumentReqRepository ecdDocumentReqs,
      LegalDocumentRepository documents,
      DocumentVersionRepository documentVersions,
      ExtractedDataRepository extractedData,
      EjdRuleBodyParser ruleBodyParser,
      LexiaRulesEngine rulesEngine,
      WritingFileRepository writingFiles,
      TitleStudyRepository titleStudies,
      TitleObservationRepository titleObservations,
      RequisitosService requisitos) {
    this.validationDefs = validationDefs;
    this.ruleDefs = ruleDefs;
    this.caseValidations = caseValidations;
    this.operationDocumentReqs = operationDocumentReqs;
    this.documentRequirements = documentRequirements;
    this.ecdDocumentReqs = ecdDocumentReqs;
    this.documents = documents;
    this.documentVersions = documentVersions;
    this.extractedData = extractedData;
    this.ruleBodyParser = ruleBodyParser;
    this.rulesEngine = rulesEngine;
    this.writingFiles = writingFiles;
    this.titleStudies = titleStudies;
    this.titleObservations = titleObservations;
    this.requisitosService = requisitos;
  }

  /**
   * Datos del caso que usan las reglas y el gate G-001, cargados una vez por request. Cada valor
   * derivado (resolución de requisitos, cantón, observaciones, snapshot del gate) se calcula la
   * primera vez que se pide y se reutiliza: no cambia con cuántos documentos tenga el caso.
   */
  public static final class DatosEvaluacion {
    private final List<LegalDocument> documentos;
    private final Map<UUID, DocumentVersion> ultimaVersion;
    private final List<ExtractedData> extraidos;
    private final Map<String, Object> derivados = new HashMap<>();

    DatosEvaluacion(
        List<LegalDocument> documentos,
        Map<UUID, DocumentVersion> ultimaVersion,
        List<ExtractedData> extraidos) {
      this.documentos = documentos;
      this.ultimaVersion = ultimaVersion;
      this.extraidos = extraidos;
    }

    /** Documentos vivos del caso, en el mismo orden que la consulta por caso (updatedAt desc). */
    public List<LegalDocument> documentos() {
      return documentos;
    }

    /** Última versión (versionNo mayor) por id de documento; sin entrada si el documento no tiene versión. */
    public Map<UUID, DocumentVersion> ultimaVersion() {
      return ultimaVersion;
    }

    public List<ExtractedData> extraidos() {
      return extraidos;
    }

    @SuppressWarnings("unchecked")
    <T> T derivado(String clave, Supplier<T> calcular) {
      if (!derivados.containsKey(clave)) {
        derivados.put(clave, calcular.get());
      }
      return (T) derivados.get(clave);
    }
  }

  /** Carga, en consultas por caso (no por documento ni por regla), lo que comparten V1–V6 y G-001. */
  public DatosEvaluacion cargarDatos(LegalCase legalCase) {
    UUID tenantId = legalCase.getTenantId();
    UUID caseId = legalCase.getId();
    List<LegalDocument> docs =
        documents.findByCaseIdAndTenantIdAndDeletedAtIsNullOrderByUpdatedAtDesc(caseId, tenantId);
    Map<UUID, DocumentVersion> ultima = new HashMap<>();
    List<UUID> ids = docs.stream().map(LegalDocument::getId).toList();
    if (!ids.isEmpty()) {
      // Orden versionNo DESC: la primera versión de cada documento es la última.
      for (DocumentVersion version :
          documentVersions.findByDocumentIdInAndTenantIdOrderByVersionNoDesc(ids, tenantId)) {
        ultima.putIfAbsent(version.getDocumentId(), version);
      }
    }
    List<ExtractedData> extraidos =
        extractedData.findByCaseIdAndTenantIdOrderByFieldLabelAsc(caseId, tenantId);
    return new DatosEvaluacion(docs, ultima, extraidos);
  }

  private static boolean debeEvaluar(LegalCase legalCase) {
    return legalCase != null
        && CaseWorkflowTypes.isOrchestrated(legalCase.getCaseType())
        && legalCase.getProcessDefinitionId() != null;
  }

  @Transactional
  public void refreshForCase(LegalCase legalCase) {
    if (!debeEvaluar(legalCase)) {
      return;
    }
    refreshForCase(legalCase, cargarDatos(legalCase));
  }

  @Transactional
  public void refreshForCase(LegalCase legalCase, DatosEvaluacion datos) {
    if (!debeEvaluar(legalCase)) {
      return;
    }
    UUID tenantId = legalCase.getTenantId();
    UUID caseId = legalCase.getId();
    UUID processId = legalCase.getProcessDefinitionId();

    Map<UUID, ValidationDef> defsById =
        validationDefs
            .findByProcessDefinitionIdAndTenantIdOrderBySortOrderAsc(processId, tenantId)
            .stream()
            .collect(Collectors.toMap(ValidationDef::getId, Function.identity()));

    Set<UUID> ruleIds =
        defsById.values().stream()
            .map(ValidationDef::getRuleDefId)
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    Map<UUID, RuleDef> rulesById =
        ruleIds.isEmpty()
            ? Map.of()
            : ruleDefs.findByTenantIdAndIdIn(tenantId, ruleIds).stream()
                .collect(Collectors.toMap(RuleDef::getId, Function.identity()));

    List<CaseValidation> validations =
        caseValidations.findByCaseIdAndTenantIdOrderByCreatedAtAsc(caseId, tenantId);
    List<ExtractedData> extractedRows = datos.extraidos();

    for (CaseValidation validation : validations) {
      ValidationDef def =
          validation.getValidationDefId() != null ? defsById.get(validation.getValidationDefId()) : null;
      if (def == null || def.getRuleDefId() == null) {
        continue;
      }
      RuleDef rule = rulesById.get(def.getRuleDefId());
      if (rule == null || !"ACTIVE".equals(rule.getStatus())) {
        continue;
      }
      var parsed = ruleBodyParser.parse(rule);
      switch (rule.getCode()) {
        case RULE_V1, "ECD.V1" -> evaluateDocumentPresence(legalCase, validation, rule, datos);
        case RULE_V2, "ECD.V2" -> evaluateDocumentIntegrity(legalCase, validation, rule, datos);
        case RULE_V3, "ECD.V3" -> evaluateDocumentVigency(legalCase, validation, rule, datos);
        case RULE_V4, "ECD.V4" ->
            applyOutcome(
                validation,
                rule,
                rulesEngine.evaluateInternalConsistency(extractedRows, rule, parsed));
        case RULE_V5 ->
            applyOutcome(
                validation, rule, rulesEngine.evaluateCrossDocument(extractedRows, rule, parsed));
        case RULE_V6 ->
            applyOutcome(
                validation,
                rule,
                rulesEngine.evaluateHumanLegalReview(rule, observacionesIa(legalCase, datos)));
        default -> {}
      }
    }
  }

  /** null si aún no hay estudio de título. */
  private List<String> observacionesIa(LegalCase legalCase, DatosEvaluacion datos) {
    return datos.derivado("observacionesIa", () -> cargarObservacionesIa(legalCase));
  }

  private List<String> cargarObservacionesIa(LegalCase legalCase) {
    UUID tenantId = legalCase.getTenantId();
    return writingFiles
        .findByCaseIdAndTenantIdAndDeletedAtIsNull(legalCase.getId(), tenantId)
        .flatMap(
            file ->
                titleStudies.findFirstByWritingFileIdAndTenantIdOrderByCreatedAtDesc(
                    file.getId(), tenantId))
        .map(
            study ->
                titleObservations
                    .findByTitleStudyIdAndTenantIdOrderByCreatedAtAsc(study.getId(), tenantId)
                    .stream()
                    .filter(row -> "OPEN".equals(row.getStatus()))
                    .map(TitleObservation::getDetail)
                    .toList())
        .orElse(null);
  }

  private void applyOutcome(
      CaseValidation validation, RuleDef rule, LexiaRulesEngine.EvaluationOutcome outcome) {
    validation.applyEvaluation(outcome.result(), outcome.evidence(), "v" + rule.getVersion());
    caseValidations.save(validation);
  }

  private void evaluateDocumentPresence(
      LegalCase legalCase, CaseValidation validation, RuleDef rule, DatosEvaluacion datos) {
    if ("ECD".equals(legalCase.getCaseType())) {
      evaluateEcdExecutivePresence(legalCase, validation, rule, datos);
      return;
    }

    boolean fisico = IngestionMode.from(legalCase.getIngestionMode()).isFisicoEscaneado();
    if (!fisico && legalCase.getProductCode() != null && !legalCase.getProductCode().isBlank()) {
      evaluateProductPresence(legalCase, validation, rule, datos);
      return;
    }
    List<String> required = resolveRequiredDocumentCodes(legalCase);
    String scopeLabel =
        legalCase.getProductCode() != null && !legalCase.getProductCode().isBlank()
            ? legalCase.getProductCode()
            : legalCase.getOperationTypeCode();
    if (fisico && (scopeLabel == null || scopeLabel.isBlank())) {
      scopeLabel = IngestionMode.EXPEDIENTE_FISICO_ESCANEADO_LABEL.toLowerCase(Locale.ROOT);
    }

    if (scopeLabel == null || scopeLabel.isBlank()) {
      validation.applyEvaluation(
          "PENDING",
          "El expediente no tiene producto BIESS ni tipo de operación: no se sabe qué documentos exigir.",
          "v" + rule.getVersion());
      caseValidations.save(validation);
      return;
    }

    if (required.isEmpty()) {
      validation.applyEvaluation(
          "OBSERVATION",
          "No hay documentos requeridos configurados para " + scopeLabel + "; revise la parametrización.",
          "v" + rule.getVersion());
      caseValidations.save(validation);
      return;
    }

    Set<String> present = presentesDe(datos.documentos());

    List<String> missing =
        required.stream()
            .filter(code -> !present.contains(code.trim().toUpperCase(Locale.ROOT)))
            .toList();

    if (missing.isEmpty()) {
      validation.applyEvaluation(
          "PASS",
          "Están cargados los " + required.size() + " documentos requeridos.",
          "v" + rule.getVersion());
    } else {
      validation.applyEvaluation(
          "FAIL",
          "Falta cargar: " + String.join(", ", nombresDocumento(legalCase, missing)) + ".",
          "v" + rule.getVersion());
    }
    caseValidations.save(validation);
  }

  /** Por qué quedó así la presencia; el gate decide por esto, no por el texto. */
  enum MotivoPresencia {
    COMPLETO,
    FALTAN_ESENCIALES,
    FALTAN_NO_ESENCIALES,
    SIN_REQUISITOS
  }

  /** Resultado de presencia documental: PASS, FAIL u OBSERVATION con su texto (solo para mostrar). */
  record PresenciaProducto(String resultado, String detalle, MotivoPresencia motivo) {}

  /** Gate G-001 con producto BIESS: solo bloquean los esenciales. */
  static DocumentAvailabilitySnapshot snapshotDe(PresenciaProducto presencia) {
    return switch (presencia.motivo()) {
      case FALTAN_ESENCIALES -> new DocumentAvailabilitySnapshot("FAIL", presencia.detalle());
      case SIN_REQUISITOS -> new DocumentAvailabilitySnapshot("REVIEW_REQUIRED", presencia.detalle());
      case FALTAN_NO_ESENCIALES -> new DocumentAvailabilitySnapshot("PASS", presencia.detalle());
      case COMPLETO -> new DocumentAvailabilitySnapshot("PASS", null);
    };
  }

  /**
   * Producto BIESS: misma resolución que wizard e ingesta (producto + cantón + condiciones
   * confirmadas). Solo los esenciales obligatorios ausentes dan FAIL; los demás obligatorios
   * (cantonales, condicionales) y el expediente sin cantón dan aviso (OBSERVATION, no bloquea).
   */
  private void evaluateProductPresence(
      LegalCase legalCase, CaseValidation validation, RuleDef rule, DatosEvaluacion datos) {
    PresenciaProducto presencia = presenciaProducto(legalCase, datos);
    validation.applyEvaluation(presencia.resultado(), presencia.detalle(), "v" + rule.getVersion());
    caseValidations.save(validation);
  }

  /** Resolución de requisitos del caso: una sola por request (V1, V3 y G-001 usan los mismos datos). */
  private Resolucion resolucion(LegalCase legalCase, DatosEvaluacion datos) {
    return datos.derivado(
        "resolucion",
        () ->
            requisitosService.resolverExpediente(
                legalCase.getTenantId(),
                legalCase.getId(),
                legalCase.getProductCode(),
                cantonDe(legalCase, datos)));
  }

  private PresenciaProducto presenciaProducto(LegalCase legalCase, DatosEvaluacion datos) {
    Resolucion resolucion = resolucion(legalCase, datos);
    if (resolucion.requisitos().isEmpty()) {
      return new PresenciaProducto(
          "OBSERVATION",
          "No hay documentos requeridos configurados para "
              + legalCase.getProductCode()
              + "; revise la parametrización.",
          MotivoPresencia.SIN_REQUISITOS);
    }
    // Tipo presente y tipo|persona presente (documento ligado a un compareciente).
    Set<String> present = new HashSet<>();
    for (LegalDocument document : datos.documentos()) {
      if (document.getDocType() != null && !document.getDocType().isBlank()) {
        String tipo = document.getDocType().trim().toUpperCase(Locale.ROOT);
        present.add(tipo);
        if (document.getComparecienteId() != null) {
          present.add(tipo + "|" + document.getComparecienteId());
        }
      }
    }
    List<String> faltanEsenciales = new java.util.ArrayList<>();
    List<String> faltanOtros = new java.util.ArrayList<>();
    Set<String> vistos = new HashSet<>();
    for (RequisitoAplicable r : resolucion.requisitos()) {
      String codigo = r.tipo().trim().toUpperCase(Locale.ROOT);
      String clave = r.comparecienteId() == null ? codigo : codigo + "|" + r.comparecienteId();
      if (!r.obligatorio() || present.contains(clave) || !vistos.add(clave + "|" + r.esencial())) {
        continue;
      }
      String nombre =
          r.descripcion() != null && !r.descripcion().isBlank()
              ? r.descripcion()
              : LexiaRulesEngine.nombreLegible(codigo);
      (r.esencial() ? faltanEsenciales : faltanOtros).add(nombre);
    }
    String avisos =
        resolucion.avisos().isEmpty() ? "" : " " + String.join(" ", resolucion.avisos());
    if (!faltanEsenciales.isEmpty()) {
      return new PresenciaProducto(
          "FAIL",
          "Faltan documentos esenciales: "
              + String.join(", ", faltanEsenciales)
              + "."
              + (faltanOtros.isEmpty() ? "" : " Además faltan: " + String.join(", ", faltanOtros) + ".")
              + avisos,
          MotivoPresencia.FALTAN_ESENCIALES);
    }
    if (!faltanOtros.isEmpty() || !avisos.isEmpty()) {
      return new PresenciaProducto(
          "OBSERVATION",
          "Están los documentos esenciales."
              + (faltanOtros.isEmpty() ? "" : " Faltan (no bloquea): " + String.join(", ", faltanOtros) + ".")
              + avisos,
          MotivoPresencia.FALTAN_NO_ESENCIALES);
    }
    return new PresenciaProducto(
        "PASS",
        "Están cargados los "
            + resolucion.requisitos().stream().filter(RequisitoAplicable::obligatorio).count()
            + " documentos requeridos.",
        MotivoPresencia.COMPLETO);
  }

  /** Cantón del expediente (writing_file); null si no lo tiene: no se asume Guayaquil. */
  private String cantonDe(LegalCase legalCase, DatosEvaluacion datos) {
    return datos.derivado("canton", () -> cantonDeConsulta(legalCase));
  }

  private String cantonDeConsulta(LegalCase legalCase) {
    return writingFiles
        .findByCaseIdAndTenantIdAndDeletedAtIsNull(legalCase.getId(), legalCase.getTenantId())
        .map(
            file ->
                file.getCanton() != null && !file.getCanton().isBlank()
                    ? file.getCanton()
                    : file.getMunicipality())
        .orElse(null);
  }

  public record DocumentAvailabilitySnapshot(String gateResult, String detail) {}

  /**
   * Misma lógica que EJD.V1 (documentos requeridos), para el gate G-001 y el workspace. Con
   * producto BIESS solo bloquean los esenciales: lo no esencial faltante pasa el gate con aviso.
   */
  @Transactional(readOnly = true)
  public DocumentAvailabilitySnapshot snapshotForGateG001(LegalCase legalCase) {
    return snapshotForGateG001(legalCase, cargarDatos(legalCase));
  }

  /** Igual que {@link #snapshotForGateG001(LegalCase)} con los datos ya cargados; el resultado se reutiliza. */
  @Transactional(readOnly = true)
  public DocumentAvailabilitySnapshot snapshotForGateG001(LegalCase legalCase, DatosEvaluacion datos) {
    return datos.derivado("snapshotG001", () -> calcularSnapshotG001(legalCase, datos));
  }

  private DocumentAvailabilitySnapshot calcularSnapshotG001(LegalCase legalCase, DatosEvaluacion datos) {
    if (IngestionMode.from(legalCase.getIngestionMode()).isFisicoEscaneado()) {
      Set<String> present = presentesDe(datos.documentos());
      String code = IngestionMode.EXPEDIENTE_FISICO_ESCANEADO;
      if (present.contains(code)) {
        return new DocumentAvailabilitySnapshot("PASS", null);
      }
      return new DocumentAvailabilitySnapshot(
          "FAIL", "Falta marcar el expediente como " + IngestionMode.EXPEDIENTE_FISICO_ESCANEADO_LABEL + ".");
    }
    if (legalCase.getProductCode() != null && !legalCase.getProductCode().isBlank()) {
      return snapshotDe(presenciaProducto(legalCase, datos));
    }
    List<String> required = resolveRequiredDocumentCodes(legalCase);
    String scopeLabel = legalCase.getOperationTypeCode();
    if (scopeLabel == null || scopeLabel.isBlank()) {
      return new DocumentAvailabilitySnapshot(
          "REVIEW_REQUIRED", "Asigne producto BIESS u operación para evaluar la documentación.");
    }
    if (required.isEmpty()) {
      return new DocumentAvailabilitySnapshot(
          "REVIEW_REQUIRED",
          "No hay documentos obligatorios configurados para " + scopeLabel + "; revise parametrización.");
    }
    Set<String> present = presentesDe(datos.documentos());
    List<String> missing =
        required.stream()
            .filter(code -> !present.contains(code.trim().toUpperCase(Locale.ROOT)))
            .toList();
    if (missing.isEmpty()) {
      return new DocumentAvailabilitySnapshot("PASS", null);
    }
    List<String> sinTipo =
        datos.documentos().stream()
            .filter(doc -> doc.getDocType() == null || doc.getDocType().isBlank())
            .map(LegalDocument::getName)
            .filter(name -> name != null && !name.isBlank())
            .toList();
    String detalle = "Falta: " + String.join(", ", nombresDocumento(legalCase, missing)) + ".";
    if (!sinTipo.isEmpty()) {
      detalle += " Sin tipo asignado: " + String.join(", ", sinTipo) + ".";
    }
    return new DocumentAvailabilitySnapshot("FAIL", detalle);
  }

  public Set<String> presentDocumentTypeCodes(DatosEvaluacion datos) {
    return presentesDe(datos.documentos());
  }

  /** Tipos (en mayúscula) de los documentos que tienen tipo asignado. */
  private static Set<String> presentesDe(List<LegalDocument> docs) {
    Set<String> present = new HashSet<>();
    for (LegalDocument document : docs) {
      if (document.getDocType() != null && !document.getDocType().isBlank()) {
        present.add(document.getDocType().trim().toUpperCase(Locale.ROOT));
      }
    }
    return present;
  }

  /** Descripción del requisito del producto; si no existe, el código en texto legible. */
  private List<String> nombresDocumento(LegalCase legalCase, List<String> codigos) {
    Map<String, DocumentRequirement> requisitos = requisitosProducto(legalCase);
    return codigos.stream()
        .map(
            codigo -> {
              DocumentRequirement requisito = requisitos.get(codigo.trim().toUpperCase(Locale.ROOT));
              return requisito != null && requisito.getDescription() != null
                  ? requisito.getDescription()
                  : LexiaRulesEngine.nombreLegible(codigo);
            })
        .toList();
  }

  private Map<String, DocumentRequirement> requisitosProducto(LegalCase legalCase) {
    if (legalCase.getProductCode() == null || legalCase.getProductCode().isBlank()) {
      return Map.of();
    }
    return documentRequirements
        .findByTenantIdAndProductCodeOrderBySortOrderAsc(
            legalCase.getTenantId(), legalCase.getProductCode().trim().toUpperCase(Locale.ROOT))
        .stream()
        .collect(
            Collectors.toMap(
                row -> row.getDocumentTypeCode().trim().toUpperCase(Locale.ROOT),
                Function.identity(),
                (primero, otro) -> primero));
  }

  private List<String> resolveRequiredDocumentCodes(LegalCase legalCase) {
    if (IngestionMode.from(legalCase.getIngestionMode()).isFisicoEscaneado()) {
      return List.of(IngestionMode.EXPEDIENTE_FISICO_ESCANEADO);
    }
    UUID tenantId = legalCase.getTenantId();
    // Con producto BIESS la presencia la evalúa evaluateProductPresence (resolución única).

    String operation = legalCase.getOperationTypeCode();
    if (operation == null || operation.isBlank()) {
      return List.of();
    }
    String op = operation.trim().toUpperCase(Locale.ROOT);
    List<EjdOperationDocumentReq> all =
        operationDocumentReqs.findByTenantIdOrderByOperationCodeAscSortOrderAsc(tenantId);
    List<String> active =
        all.stream()
            .filter(row -> !row.isDeprecated())
            .filter(row -> op.equals(row.getOperationCode()))
            .map(EjdOperationDocumentReq::getDocumentTypeCode)
            .toList();
    if (!active.isEmpty()) {
      return active;
    }
    // Fallback legacy (filas deprecated conservadas)
    return all.stream()
        .filter(row -> op.equals(row.getOperationCode()))
        .map(EjdOperationDocumentReq::getDocumentTypeCode)
        .toList();
  }

  private void evaluateDocumentIntegrity(
      LegalCase legalCase, CaseValidation validation, RuleDef rule, DatosEvaluacion datos) {
    List<LegalDocument> docs = datos.documentos();
    if (docs.isEmpty()) {
      validation.applyEvaluation(
          "PENDING", "Aún no hay documentos cargados para revisar su integridad.", "v" + rule.getVersion());
      caseValidations.save(validation);
      return;
    }
    List<String> problems = new java.util.ArrayList<>();
    for (LegalDocument document : docs) {
      if (document.getDocType() == null || document.getDocType().isBlank()) {
        problems.add("'" + document.getName() + "' no tiene tipo de documento asignado");
        continue;
      }
      Optional<DocumentVersion> version = Optional.ofNullable(datos.ultimaVersion().get(document.getId()));
      if (version.isEmpty()) {
        problems.add("'" + document.getName() + "' no tiene ninguna versión almacenada");
        continue;
      }
      String status = version.get().getStatus();
      if (!"PROCESSED".equals(status) && !"STORED".equals(status)) {
        problems.add("'" + document.getName() + "' sigue en estado " + status);
      }
    }
    if (problems.isEmpty()) {
      validation.applyEvaluation(
          "PASS", docs.size() + " documento(s) con su archivo almacenado.", "v" + rule.getVersion());
    } else {
      validation.applyEvaluation(
          "FAIL",
          String.join("; ", problems) + ".",
          "v" + rule.getVersion());
    }
    caseValidations.save(validation);
  }

  private void evaluateEcdExecutivePresence(
      LegalCase legalCase, CaseValidation validation, RuleDef rule, DatosEvaluacion datos) {
    UUID tenantId = legalCase.getTenantId();
    List<String> required =
        ecdDocumentReqs.findByTenantIdOrderBySortOrderAsc(tenantId).stream()
            .map(EcdDocumentReq::getDocumentTypeCode)
            .map(code -> code.trim().toUpperCase(Locale.ROOT))
            .toList();
    if (required.isEmpty()) {
      required = List.of("TITULO_EJECUTIVO");
    }

    Set<String> present = presentesDe(datos.documentos());

    List<String> missing = required.stream().filter(code -> !present.contains(code)).toList();
    if (missing.isEmpty()) {
      validation.applyEvaluation(
          "PASS", "Están cargados los " + required.size() + " documentos requeridos.", "v" + rule.getVersion());
    } else {
      validation.applyEvaluation(
          "FAIL",
          "Falta cargar: "
              + String.join(", ", missing.stream().map(LexiaRulesEngine::nombreLegible).toList())
              + ".",
          "v" + rule.getVersion());
    }
    caseValidations.save(validation);
  }

  private void evaluateDocumentVigency(
      LegalCase legalCase, CaseValidation validation, RuleDef rule, DatosEvaluacion datos) {
    List<LegalDocument> typedDocs =
        datos.documentos().stream()
            .filter(doc -> doc.getDocType() != null && !doc.getDocType().isBlank())
            .toList();
    if (typedDocs.isEmpty()) {
      validation.applyEvaluation(
          "PENDING",
          "Aún no hay documentos clasificados para revisar su vigencia.",
          "v" + rule.getVersion());
      caseValidations.save(validation);
      return;
    }
    if (vigenciaService == null) {
      // Sin servicio de vigencia (entorno sin auth), usar texto de aviso genérico.
      validation.applyEvaluation(
          "OBSERVATION",
          "Verifique manualmente la vigencia de los " + typedDocs.size() + " documento(s) clasificado(s).",
          "v" + rule.getVersion());
      caseValidations.save(validation);
      return;
    }
    Resolucion resolucion = resolucion(legalCase, datos);
    Set<String> tiposEsenciales =
        resolucion.requisitos().stream()
            .filter(r -> r.obligatorio() && r.esencial())
            .map(r -> r.tipo().trim().toUpperCase(Locale.ROOT))
            .collect(Collectors.toSet());
    List<ResultadoVigencia> resultados =
        vigenciaService.calcular(
            legalCase.getTenantId(),
            legalCase.getId(),
            typedDocs,
            resolucion.requisitos());
    List<String> vencidos = new ArrayList<>();
    List<String> porVencer = new ArrayList<>();
    List<String> sinFecha = new ArrayList<>();
    List<String> ambiguas = new ArrayList<>();
    boolean poderVencido = false;
    for (ResultadoVigencia r : resultados) {
      String tipo = r.docType().toUpperCase(Locale.ROOT);
      if (r.estado() == EstadoVigencia.VENCIDO) {
        vencidos.add(r.docNombre() + " (" + r.fechaEfectiva() + ")");
        if ("PODER".equals(tipo)) {
          poderVencido = true;
        }
      } else if (r.estado() == EstadoVigencia.POR_VENCER) {
        porVencer.add(r.docNombre() + " (vence " + r.fechaEfectiva() + ")");
      } else if (r.estado() == EstadoVigencia.SIN_FECHA) {
        sinFecha.add(r.docNombre());
      } else if (r.estado() == EstadoVigencia.FECHA_AMBIGUA) {
        ambiguas.add(r.docNombre());
      }
    }
    boolean hayEsencialVencido =
        resultados.stream()
            .anyMatch(
                r ->
                    r.estado() == EstadoVigencia.VENCIDO
                        && tiposEsenciales.contains(r.docType().toUpperCase(Locale.ROOT)));
    if (vencidos.isEmpty() && porVencer.isEmpty() && sinFecha.isEmpty() && ambiguas.isEmpty()) {
      validation.applyEvaluation("PASS", "Todos los documentos están vigentes.", "v" + rule.getVersion());
    } else {
      StringBuilder sb = new StringBuilder();
      if (!vencidos.isEmpty()) {
        sb.append("Vencidos: ").append(String.join(", ", vencidos)).append(". ");
      }
      if (poderVencido) {
        sb.append("El poder está vencido: requiere RAZÓN DE VIGENCIA DE PODER. ");
      }
      if (!porVencer.isEmpty()) {
        sb.append("Por vencer: ").append(String.join(", ", porVencer)).append(". ");
      }
      if (!sinFecha.isEmpty()) {
        sb.append("Sin fecha de vigencia: ").append(String.join(", ", sinFecha)).append(". ");
      }
      if (!ambiguas.isEmpty()) {
        sb.append("Fecha ambigua (confirme día y mes): ").append(String.join(", ", ambiguas)).append(". ");
      }
      String resultado = hayEsencialVencido ? "FAIL" : "OBSERVATION";
      validation.applyEvaluation(resultado, sb.toString().trim(), "v" + rule.getVersion());
    }
    caseValidations.save(validation);
  }
}
