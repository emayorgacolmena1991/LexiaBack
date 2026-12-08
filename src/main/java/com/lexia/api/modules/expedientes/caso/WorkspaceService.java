package com.lexia.api.modules.expedientes.caso;

import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthException;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.ActionItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.AttentionItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.AuditItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.DataItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.DocumentItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.ExceptionItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.GateItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.LegalReviewItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.NextActionItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.NoteItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.ParticipantItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.SituationItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.StageItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.TaskItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.TimelineItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.ValidationItem;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.ValidationSummary;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.WorkspaceResponse;
import com.lexia.api.modules.identity.AppUser;
import com.lexia.api.modules.identity.AppUserRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.identity.Membership;
import com.lexia.api.modules.identity.MembershipRepository;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.transaction.annotation.Transactional;
import com.lexia.api.modules.expedientes.documentos.DocumentVersion;
import com.lexia.api.modules.expedientes.documentos.DocumentVersionRepository;
import com.lexia.api.modules.expedientes.documentos.DocumentoTextoOcr;
import com.lexia.api.modules.expedientes.documentos.DocumentoTextoOcrRepository;
import com.lexia.api.modules.expedientes.documentos.ExpedienteDocumentoStorage;
import com.lexia.api.modules.expedientes.escrituracion.secuencial.ExpedienteEstadoService;
import com.lexia.api.modules.expedientes.ejd.EjdCaseExceptionSyncService;
import com.lexia.api.modules.expedientes.ejd.EjdGateEvaluationService;
import com.lexia.api.modules.expedientes.ejd.EjdIntegrationService;
import com.lexia.api.modules.expedientes.ejd.EjdValidationEvaluationService;
import com.lexia.api.modules.expedientes.documentos.ExtractedData;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import com.lexia.api.modules.expedientes.proceso.GateDef;
import com.lexia.api.modules.expedientes.proceso.GateDefRepository;
import com.lexia.api.modules.expedientes.documentos.LegalDocument;
import com.lexia.api.modules.expedientes.documentos.LegalDocumentRepository;
import com.lexia.api.modules.expedientes.proceso.ProcessStageDef;
import com.lexia.api.modules.expedientes.proceso.ProcessStageDefRepository;
import com.lexia.api.modules.expedientes.proceso.ValidationDef;
import com.lexia.api.modules.expedientes.proceso.ValidationDefRepository;

@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class WorkspaceService {

  private static final Logger LOG = LoggerFactory.getLogger(WorkspaceService.class);

  private static final String KIND_IA = "Asistencia IA";
  private static final String CODIGO_EVALUACION_JURIDICA = "V6";

  private static final DateTimeFormatter GRID_DATE =
      DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.forLanguageTag("es-CO"))
          .withZone(ZoneOffset.UTC);
  private static final DateTimeFormatter NOTE_DATE =
      DateTimeFormatter.ofPattern("dd MMM yyyy · HH:mm", Locale.forLanguageTag("es-CO"))
          .withZone(ZoneOffset.UTC);

  private final LegalCaseRepository legalCases;
  private final AuthorizationService authorization;
  private final MembershipRepository memberships;
  private final AppUserRepository users;
  private final ProcessStageDefRepository stageDefs;
  private final CaseStageRepository caseStages;
  private final CasePartyRepository caseParties;
  private final GateDefRepository gateDefs;
  private final CaseGateRepository caseGates;
  private final CaseValidationRepository caseValidations;
  private final LegalDocumentRepository documents;
  private final DocumentVersionRepository documentVersions;
  private final CaseNoteRepository caseNotes;
  private final CaseActionRepository caseActions;
  private final EjdValidationEvaluationService validationEvaluation;
  private final EjdIntegrationService ejdIntegrations;
  private final CaseStageTransitionService stageTransitions;
  private final EjdGateEvaluationService gateEvaluation;
  private final ExtractedDataRepository extractedData;
  private final EjdCaseExceptionSyncService exceptionSync;
  private final CaseExceptionRepository caseExceptions;
  private final ValidationDefRepository validationDefs;
  private final ExpedienteDocumentoStorage documentStorage;
  private final ExpedienteEstadoService expedienteEstado;
  private final DocumentoTextoOcrRepository documentoTextoOcr;
  private final EvaluacionHuella evaluacionHuella;

  public WorkspaceService(
      LegalCaseRepository legalCases,
      AuthorizationService authorization,
      MembershipRepository memberships,
      AppUserRepository users,
      ProcessStageDefRepository stageDefs,
      CaseStageRepository caseStages,
      CasePartyRepository caseParties,
      GateDefRepository gateDefs,
      CaseGateRepository caseGates,
      CaseValidationRepository caseValidations,
      LegalDocumentRepository documents,
      DocumentVersionRepository documentVersions,
      CaseNoteRepository caseNotes,
      CaseActionRepository caseActions,
      EjdValidationEvaluationService validationEvaluation,
      EjdIntegrationService ejdIntegrations,
      CaseStageTransitionService stageTransitions,
      EjdGateEvaluationService gateEvaluation,
      ExtractedDataRepository extractedData,
      EjdCaseExceptionSyncService exceptionSync,
      CaseExceptionRepository caseExceptions,
      ValidationDefRepository validationDefs,
      ExpedienteDocumentoStorage documentStorage,
      ExpedienteEstadoService expedienteEstado,
      DocumentoTextoOcrRepository documentoTextoOcr,
      EvaluacionHuella evaluacionHuella) {
    this.legalCases = legalCases;
    this.authorization = authorization;
    this.memberships = memberships;
    this.users = users;
    this.stageDefs = stageDefs;
    this.caseStages = caseStages;
    this.caseParties = caseParties;
    this.gateDefs = gateDefs;
    this.caseGates = caseGates;
    this.caseValidations = caseValidations;
    this.documents = documents;
    this.documentVersions = documentVersions;
    this.caseNotes = caseNotes;
    this.caseActions = caseActions;
    this.validationEvaluation = validationEvaluation;
    this.ejdIntegrations = ejdIntegrations;
    this.stageTransitions = stageTransitions;
    this.gateEvaluation = gateEvaluation;
    this.extractedData = extractedData;
    this.exceptionSync = exceptionSync;
    this.caseExceptions = caseExceptions;
    this.validationDefs = validationDefs;
    this.documentStorage = documentStorage;
    this.expedienteEstado = expedienteEstado;
    this.documentoTextoOcr = documentoTextoOcr;
    this.evaluacionHuella = evaluacionHuella;
  }

  @Transactional
  public WorkspaceResponse getWorkspace(UUID caseId) {
    authorization.requirePermission("expedientes:caso:leer");
    UUID tenantId = AuthContext.require().tenantId();
    LegalCase legalCase =
        legalCases
            .findByIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId)
            .orElseThrow(
                () -> new AuthException(HttpStatus.NOT_FOUND, "NOT_FOUND", "Expediente no encontrado."));
    CaseReadScope.assertCanRead(authorization, legalCase.getResponsibleMembershipId());

    EjdValidationEvaluationService.DatosEvaluacion datos =
        validationEvaluation.cargarDatos(legalCase);
    // Si nada de lo que alimenta la evaluación cambió, no se reevalúa ni se escribe.
    String huella = huellaSiPosible(legalCase);
    if (huella == null || !evaluacionHuella.vigente(tenantId, caseId, huella)) {
      validationEvaluation.refreshForCase(legalCase, datos);
      gateEvaluation.refreshForCase(legalCase, datos);
      exceptionSync.syncForCase(legalCase);
      if (huella != null) {
        evaluacionHuella.guardar(tenantId, caseId, huella);
      }
    }

    String responsible = resolveResponsible(legalCase.getResponsibleMembershipId());
    Map<UUID, ProcessStageDef> stageDefById = loadStageDefinitions(legalCase.getProcessDefinitionId(), tenantId);
    ExpedienteEstadoService.EtapaYWizard etapaYWizard =
        expedienteEstado.etapaYWizard(legalCase, tenantId, datos.extraidos());
    ExpedienteEstadoService.EtapaOperativa etapaOperativa = etapaYWizard.etapa();
    List<StageItem> stages = buildStages(caseId, tenantId, stageDefById, etapaOperativa.code());
    String currentStage = etapaOperativa.label();

    List<ParticipantItem> participants = buildParticipants(caseId, tenantId);
    String clientRef = participants.stream()
        .filter(item -> "client".equals(item.kind()))
        .map(ParticipantItem::name)
        .findFirst()
        .orElse("—");

    List<DocumentItem> documentItems = buildDocuments(datos, caseId, tenantId);
    List<ValidationItem> validations =
        buildValidations(legalCase.getProcessDefinitionId(), caseId, tenantId);
    ValidationSummary validationSummary = summarizeValidations(validations);
    List<GateItem> gates = buildGates(legalCase, datos);
    List<NoteItem> notes = buildNotes(caseId, tenantId);
    List<ActionItem> actions = buildActions(caseId, tenantId);
    List<TimelineItem> recentActivity = buildRecentActivity(notes, actions, validations);

    String statusLabel = mapStatusLabel(legalCase.getStatus());
    AttentionItem attention = buildAttention(validations, gates, currentStage, responsible);
    String currentStageCode =
        "notary".equals(etapaOperativa.code())
            ? "e4"
            : etapaOperativa.code();
    List<WorkspaceDtos.StageConnectorItem> stageConnectors =
        CaseWorkflowTypes.isOrchestrated(legalCase.getCaseType())
            ? ejdIntegrations.connectorsForStage(tenantId, currentStageCode).stream()
                .map(
                    item ->
                        new WorkspaceDtos.StageConnectorItem(
                            item.code(), item.name(), item.enabled(), item.lastCallStatus()))
                .toList()
            : List.of();
    WorkspaceDtos.StageTransitionOptions stageTransition =
        stageTransitions.preview(caseId, tenantId);
    int wizardStep =
        "EJD".equals(legalCase.getCaseType())
            ? etapaYWizard.wizardStep()
            : 0;

    return new WorkspaceResponse(
        legalCase.getId(),
        false,
        legalCase.getCode(),
        legalCase.getCaseType(),
        legalCase.getVertical(),
        legalCase.getSubject(),
        statusLabel,
        currentStage,
        responsible,
        GRID_DATE.format(legalCase.getUpdatedAt()),
        clientRef,
        attention,
        stages,
        participants,
        documentItems.stream().limit(3).toList(),
        documentItems,
        buildDataItems(datos.extraidos()),
        validations,
        validationSummary,
        List.of(),
        buildExceptions(caseId, tenantId, responsible),
        actions,
        List.of(),
        new LegalReviewItem("Pendiente", responsible, "—", "—", "—", false),
        new NextActionItem(attention.nextAction(), responsible, "—"),
        new SituationItem(statusLabel, currentStage, attention.headline()),
        recentActivity,
        notes,
        gates,
        stageConnectors,
        stageTransition,
        wizardStep);
  }

  /** Huella del caso. Si no se puede calcular, devuelve null y se evalúa como antes. */
  private String huellaSiPosible(LegalCase legalCase) {
    try {
      String h =
          evaluacionHuella.calcular(
              legalCase.getTenantId(), legalCase.getId(), legalCase.getProcessDefinitionId());
      return h;
    } catch (RuntimeException e) {
      LOG.warn("No se pudo calcular la huella del caso {}; se evalúa sin caché.", legalCase.getId(), e);
      return null;
    }
  }

  private Map<UUID, ProcessStageDef> loadStageDefinitions(UUID processDefinitionId, UUID tenantId) {
    if (processDefinitionId == null) {
      return Map.of();
    }
    Map<UUID, ProcessStageDef> map = new HashMap<>();
    for (ProcessStageDef definition :
        stageDefs.findByProcessDefinitionIdAndTenantIdOrderBySortOrderAsc(
            processDefinitionId, tenantId)) {
      map.put(definition.getId(), definition);
    }
    return map;
  }

  private List<StageItem> buildStages(
      UUID caseId,
      UUID tenantId,
      Map<UUID, ProcessStageDef> stageDefById,
      String operationalStageCode) {
    List<CaseStage> rows = new ArrayList<>(
        caseStages.findByCaseIdAndTenantIdOrderByStartedAtAsc(caseId, tenantId));
    if (rows.isEmpty()) {
      return List.of();
    }
    rows.sort(
        Comparator.comparingInt(
            row -> {
              ProcessStageDef definition = stageDefById.get(row.getStageDefId());
              return definition != null ? definition.getSortOrder() : 0;
            }));
  final boolean inNotary = "notary".equalsIgnoreCase(operationalStageCode);
  final String opCode =
        inNotary ? "e4" : operationalStageCode == null ? "e1" : operationalStageCode.toLowerCase(Locale.ROOT);
    int operationalOrder = stageOrder(opCode, stageDefById);

    List<StageItem> stages = new ArrayList<>();
    for (CaseStage row : rows) {
      ProcessStageDef definition = stageDefById.get(row.getStageDefId());
      if (definition == null || !definition.isActive() || definition.getDeprecatedAt() != null) {
        continue;
      }
      int order = definition.getSortOrder();
      String uiStatus;
      if (inNotary) {
        uiStatus = "completed";
      } else if (definition.getCode().equalsIgnoreCase(opCode)) {
        uiStatus = "current";
      } else if (order < operationalOrder) {
        uiStatus = "completed";
      } else {
        uiStatus = "pending";
      }
      stages.add(
          new StageItem(
              definition.getCode(),
              definition.getLabel(),
              definition.getShortLabel(),
              definition.getLabel(),
              uiStatus));
    }
    return stages;
  }

  private static int stageOrder(String code, Map<UUID, ProcessStageDef> stageDefById) {
    for (ProcessStageDef def : stageDefById.values()) {
      if (code.equalsIgnoreCase(def.getCode())) {
        return def.getSortOrder();
      }
    }
    return switch (code) {
      case "e2" -> 2;
      case "e3" -> 3;
      case "e4" -> 4;
      default -> 1;
    };
  }

  private List<ParticipantItem> buildParticipants(UUID caseId, UUID tenantId) {
    return caseParties.findByCaseIdAndTenantIdAndDeletedAtIsNullOrderByCreatedAtAsc(caseId, tenantId)
        .stream()
        .map(
            party ->
                new ParticipantItem(
                    party.getDisplayName(),
                    party.getRoleLabel() != null ? party.getRoleLabel() : "Participante",
                    mapPartyKind(party.getKind()),
                    initials(party.getDisplayName()),
                    false))
        .toList();
  }

  /** Versiones y documentos salen de datos (una consulta por tabla, no por documento). */
  private List<DocumentItem> buildDocuments(
      EjdValidationEvaluationService.DatosEvaluacion datos, UUID caseId, UUID tenantId) {
    Map<String, String> estadosOcr = new HashMap<>();
    for (DocumentoTextoOcr row : documentoTextoOcr.findByIdExpedienteOrderByCreatedAtAsc(caseId.toString())) {
      if (tenantId.equals(row.getTenantId())) {
        estadosOcr.put(row.getIdDocumento(), row.getEstadoDoc());
      }
    }
    return datos.documentos().stream()
        .map(
            document ->
                toDocumentItem(
                    document,
                    datos.ultimaVersion().get(document.getId()),
                    estadosOcr.get(document.getId().toString())))
        .toList();
  }

  private DocumentItem toDocumentItem(LegalDocument document, DocumentVersion version, String estadoOcr) {
    return new DocumentItem(
        document.getId(),
        document.getName(),
        document.getDocType() != null ? document.getDocType() : "Documento",
        version != null ? "v" + version.getVersionNo() : "—",
        version != null ? mapDocumentStatus(version.getStatus()) : "Sin versión",
        version != null ? mapDocumentOrigin(version.getOrigin()) : "—",
        version != null
            ? mapDocumentProcessing(estadoProcesamiento(version.getStatus(), estadoOcr))
            : "—",
        GRID_DATE.format(document.getUpdatedAt()),
        version != null ? formatSize(documentStorage.size(version.getStorageKey())) : null,
        version != null ? mimeLabel(version.getMimeType()) : null,
        version != null ? version.getContentHash() : null,
        false);
  }

  /** null si el archivo no está en este disco: mostrar un peso inventado sería peor que omitirlo. */
  static String formatSize(long bytes) {
    if (bytes <= 0) {
      return null;
    }
    if (bytes < 1024) {
      return bytes + " B";
    }
    if (bytes < 1024 * 1024) {
      return Math.round(bytes / 1024.0) + " KB";
    }
    return String.format(Locale.ROOT, "%.1f MB", bytes / (1024.0 * 1024.0));
  }

  static String mimeLabel(String mime) {
    if (mime == null) {
      return null;
    }
    return switch (mime.toLowerCase(Locale.ROOT)) {
      case "application/pdf" -> "PDF";
      case "image/jpeg", "image/jpg" -> "JPG";
      case "image/png" -> "PNG";
      case "image/tiff" -> "TIFF";
      default -> null;
    };
  }

  private List<ValidationItem> buildValidations(UUID processDefinitionId, UUID caseId, UUID tenantId) {
    Map<UUID, String> codes = new HashMap<>();
    if (processDefinitionId != null) {
      for (ValidationDef definition :
          validationDefs.findByProcessDefinitionIdAndTenantIdOrderBySortOrderAsc(
              processDefinitionId, tenantId)) {
        codes.put(definition.getId(), definition.getCode());
      }
    }
    return caseValidations.findByCaseIdAndTenantIdOrderByCreatedAtAsc(caseId, tenantId).stream()
        .map(
            validation ->
                new ValidationItem(
                    validation.getId(),
                    validation.getLabel(),
                    CODIGO_EVALUACION_JURIDICA.equals(codes.get(validation.getValidationDefId()))
                        ? KIND_IA
                        : validation.getKind(),
                    mapValidationResult(validation.getResult()),
                    validation.getEvidence() != null ? validation.getEvidence() : "—",
                    validation.getRuleVersion() != null ? validation.getRuleVersion() : "—",
                    mapValidationReview(validation.getResult()),
                    codes.getOrDefault(validation.getValidationDefId(), ""),
                    false))
        .toList();
  }

  private ValidationSummary summarizeValidations(List<ValidationItem> validations) {
    int completed = 0;
    int pending = 0;
    int observation = 0;
    for (ValidationItem validation : validations) {
      switch (validation.result()) {
        case "Cumple" -> completed++;
        case "Revisión requerida" -> observation++;
        default -> pending++;
      }
    }
    return new ValidationSummary(completed, pending, observation);
  }

  private List<GateItem> buildGates(LegalCase legalCase, EjdValidationEvaluationService.DatosEvaluacion datos) {
    UUID processDefinitionId = legalCase.getProcessDefinitionId();
    UUID caseId = legalCase.getId();
    UUID tenantId = legalCase.getTenantId();
    if (processDefinitionId == null) {
      return List.of();
    }
    Map<UUID, GateDef> definitions = new HashMap<>();
    for (GateDef gateDef :
        gateDefs.findByProcessDefinitionIdAndTenantIdOrderBySortOrderAsc(processDefinitionId, tenantId)) {
      definitions.put(gateDef.getId(), gateDef);
    }
    return caseGates.findByCaseIdAndTenantIdOrderByGateDefIdAsc(caseId, tenantId).stream()
        .map(
            gate -> {
              GateDef definition = definitions.get(gate.getGateDefId());
              String code = definition != null ? definition.getCode() : "—";
              String detail = gateDetailForUi(legalCase, code, gate.getResult(), datos);
              return new GateItem(
                  gate.getId(),
                  code,
                  definition != null ? definition.getQuestion() : "Gate",
                  mapGateResult(gate.getResult()),
                  gate.getResult(),
                  detail);
            })
        .sorted(
            Comparator.comparingInt(
                gate ->
                    definitions.values().stream()
                        .filter(def -> def.getQuestion().equals(gate.question()))
                        .map(GateDef::getSortOrder)
                        .findFirst()
                        .orElse(0)))
        .toList();
  }

  private String gateDetailForUi(
      LegalCase legalCase, String code, String resultCode, EjdValidationEvaluationService.DatosEvaluacion datos) {
    if (!"G-001".equals(code)) {
      return null;
    }
    if (!"FAIL".equals(resultCode) && !"REVIEW_REQUIRED".equals(resultCode)) {
      return null;
    }
    var snapshot = validationEvaluation.snapshotForGateG001(legalCase, datos);
    return snapshot.detail();
  }

  /** Usuarios por id en una sola consulta (antes un findById por nota o acción). */
  private Map<UUID, AppUser> usuariosPorId(List<UUID> ids) {
    List<UUID> unicos = ids.stream().filter(Objects::nonNull).distinct().toList();
    if (unicos.isEmpty()) {
      return Map.of();
    }
    return users.findAllById(unicos).stream()
        .collect(Collectors.toMap(AppUser::getId, Function.identity(), (a, b) -> a));
  }

  private List<NoteItem> buildNotes(UUID caseId, UUID tenantId) {
    List<CaseNote> notas =
        caseNotes.findByCaseIdAndTenantIdAndDeletedAtIsNullOrderByCreatedAtDesc(caseId, tenantId);
    Map<UUID, AppUser> autores = usuariosPorId(notas.stream().map(CaseNote::getAuthorUserId).toList());
    return notas.stream()
        .map(note -> toNoteItem(note, autores))
        .toList();
  }

  private NoteItem toNoteItem(CaseNote note, Map<UUID, AppUser> autores) {
    AppUser author =
        note.getAuthorUserId() != null
            ? autores.get(note.getAuthorUserId())
            : null;
    String name = author != null ? author.getDisplayName() : "Sistema";
    return new NoteItem(
        note.getId(),
        name,
        initials(name),
        NOTE_DATE.format(note.getCreatedAt()),
        note.getContent(),
        false);
  }

  private List<ActionItem> buildActions(UUID caseId, UUID tenantId) {
    List<CaseAction> acciones = caseActions.findByCaseIdAndTenantIdOrderByCreatedAtDesc(caseId, tenantId);
    Map<UUID, AppUser> actores = usuariosPorId(acciones.stream().map(CaseAction::getActorUserId).toList());
    return acciones.stream()
        .map(accion -> toActionItem(accion, actores))
        .toList();
  }

  private ActionItem toActionItem(CaseAction action, Map<UUID, AppUser> actores) {
    AppUser actor =
        action.getActorUserId() != null
            ? actores.get(action.getActorUserId())
            : null;
    Instant when = action.getActedAt() != null ? action.getActedAt() : action.getCreatedAt();
    return new ActionItem(
        action.getId(),
        action.getTitle(),
        action.getActionType() != null ? action.getActionType() : "—",
        action.getStatus(),
        GRID_DATE.format(when),
        actor != null ? actor.getDisplayName() : "Sistema",
        "—",
        false);
  }

  private List<TimelineItem> buildRecentActivity(
      List<NoteItem> notes, List<ActionItem> actions, List<ValidationItem> validations) {
    List<TimelineItem> items = new ArrayList<>();
    for (NoteItem note : notes) {
      items.add(
          new TimelineItem(
              "Nota registrada",
              note.content(),
              note.datetime(),
              note.author(),
              null,
              "comment"));
    }
    for (ActionItem action : actions) {
      items.add(
          new TimelineItem(
              action.title(),
              action.type(),
              action.date(),
              action.actor(),
              action.evidence(),
              "state"));
    }
    for (ValidationItem validation : validations) {
      if ("No ejecutada".equals(validation.result())) {
        continue;
      }
      items.add(
          new TimelineItem(
              validation.label(),
              validation.result(),
              "—",
              validation.review(),
              validation.evidence(),
              "validation"));
    }
    return items.stream().limit(8).toList();
  }

  static AttentionItem buildAttention(
      List<ValidationItem> validations,
      List<GateItem> gates,
      String currentStage,
      String responsible) {
    ValidationItem pending =
        validations.stream()
            .filter(item -> !"Cumple".equals(item.result()) && !"No aplica".equals(item.result()))
            .findFirst()
            .orElse(null);
    if (pending != null) {
      return new AttentionItem(
          "Requiere atención",
          pending.label(),
          "Revisar validación",
          responsible,
          pending.code());
    }
    GateItem gate =
        gates.stream()
            .filter(
                item ->
                    "REVIEW_REQUIRED".equals(item.resultCode())
                        || "NOT_EVALUATED".equals(item.resultCode()))
            .findFirst()
            .orElse(null);
    if (gate != null) {
      return new AttentionItem(
          "Requiere atención", gate.question(), "Resolver gate", responsible, gate.code());
    }
    return new AttentionItem(
        "En curso",
        "Etapa actual: " + currentStage,
        "Continuar expediente",
        responsible,
        null);
  }

  private String resolveResponsible(UUID membershipId) {
    if (membershipId == null) {
      return "—";
    }
    Membership membership = memberships.findById(membershipId).orElse(null);
    if (membership == null) {
      return "—";
    }
    AppUser user = users.findById(membership.getUserId()).orElse(null);
    return user != null ? user.getDisplayName() : "—";
  }

  private static String mapPartyKind(String kind) {
    return switch (kind) {
      case "CLIENT" -> "client";
      case "PARTY" -> "party";
      default -> "other";
    };
  }

  private static String mapStatusLabel(String status) {
    return switch (status) {
      case "DRAFT" -> "En trámite";
      case "IN_REVIEW" -> "En revisión";
      case "WITH_OBSERVATION" -> "Con observación";
      case "PENDING" -> "Pendiente";
      case "EXCEPTION" -> "Con excepción";
      case "CLOSED" -> "Cerrado";
      default -> status;
    };
  }

  private static String mapValidationResult(String result) {
    return switch (result) {
      case "PASS" -> "Cumple";
      case "FAIL" -> "No cumple";
      case "PENDING" -> "Pendiente";
      case "OBSERVATION" -> "Revisión requerida";
      case "REVIEW_REQUIRED" -> "Revisión requerida";
      case "NOT_APPLICABLE" -> "No aplica";
      default -> "No ejecutada";
    };
  }

  private static String mapValidationReview(String result) {
    return switch (result) {
      case "PASS", "FAIL", "NOT_APPLICABLE" -> "Automática";
      default -> "Pendiente";
    };
  }

  private static String mapGateResult(String result) {
    return switch (result) {
      case "PASS", "YES" -> "Cumple";
      case "FAIL", "NO" -> "No cumple";
      case "REVIEW_REQUIRED" -> "Revisión pendiente";
      case "NOT_EVALUATED" -> "No evaluado";
      default -> result;
    };
  }

  private static String mapDocumentStatus(String status) {
    return switch (status) {
      case "STORED" -> "Almacenado";
      case "PROCESSING" -> "Procesando";
      case "PROCESSED" -> "Procesado";
      default -> status;
    };
  }

  private static String mapDocumentOrigin(String origin) {
    return switch (origin) {
      case "UPLOAD" -> "Carga manual";
      case "INTEGRATION" -> "Integración";
      default -> origin;
    };
  }

  /** Nada actualiza document_version.status tras la carga: el OCR real vive en documento_texto_ocr. */
  static String estadoProcesamiento(String versionStatus, String estadoOcr) {
    if (estadoOcr == null || estadoOcr.isBlank()) {
      return versionStatus;
    }
    return switch (estadoOcr.trim().toUpperCase(Locale.ROOT)) {
      case "LEGIBLE" -> "PROCESSED";
      case "EN_PROCESO" -> "PROCESSING";
      default -> "REVIEW_REQUIRED";
    };
  }

  static String mapDocumentProcessing(String status) {
    return switch (status) {
      case "PROCESSED" -> "Procesado (OCR)";
      case "PROCESSING" -> "Procesando...";
      case "STORED" -> "Sin procesar";
      case "REVIEW_REQUIRED" -> "Pendiente revisión";
      default -> "Pendiente";
    };
  }

  private static String initials(String name) {
    return java.util.Arrays.stream(name.split("\\s+"))
        .filter(part -> !part.isBlank())
        .limit(2)
        .map(part -> part.substring(0, 1).toUpperCase(Locale.ROOT))
        .reduce("", String::concat);
  }

  private List<ExceptionItem> buildExceptions(UUID caseId, UUID tenantId, String defaultOwner) {
    Instant now = Instant.now();
    return caseExceptions.findByCaseIdAndTenantIdOrderByCreatedAtDesc(caseId, tenantId).stream()
        .map(
            row ->
                new ExceptionItem(
                    row.getId(),
                    row.getTitle(),
                    mapExceptionType(row.getExceptionType()),
                    mapExceptionSeverity(row.getSeverity()),
                    resolveExceptionOwner(row.getOwnerMembershipId(), defaultOwner),
                    formatExceptionAge(row.getCreatedAt(), now),
                    mapExceptionStatus(row.getStatus()),
                    row.getDetail() != null ? row.getDetail() : "—",
                    row.getWhy() != null ? row.getWhy() : "—",
                    row.getEvidence() != null ? row.getEvidence() : "—",
                    row.getResolution() != null ? row.getResolution() : "—",
                    false))
        .toList();
  }

  private String resolveExceptionOwner(UUID membershipId, String fallback) {
    if (membershipId == null) {
      return fallback;
    }
    return resolveResponsible(membershipId);
  }

  private static String mapExceptionType(String type) {
    if ("VALIDATION_FAIL".equals(type)) {
      return "Validación";
    }
    return type != null ? type : "—";
  }

  private static String mapExceptionSeverity(String severity) {
    return switch (severity) {
      case "CRITICA" -> "Crítica";
      case "ALTA" -> "Alta";
      case "MEDIA" -> "Media";
      case "BAJA" -> "Baja";
      default -> severity != null ? severity : "Media";
    };
  }

  private static String mapExceptionStatus(String status) {
    return switch (status) {
      case "OPEN" -> "Abierta";
      case "RESOLVED" -> "Resuelta";
      default -> status;
    };
  }

  private static String formatExceptionAge(Instant createdAt, Instant now) {
    if (createdAt == null) {
      return "—";
    }
    long hours = java.time.Duration.between(createdAt, now).toHours();
    if (hours < 1) {
      return "Hace minutos";
    }
    if (hours < 48) {
      return "Hace " + hours + " h";
    }
    long days = hours / 24;
    return "Hace " + days + " d";
  }

  private List<DataItem> buildDataItems(List<ExtractedData> filas) {
    return filas.stream()
        .map(
            row ->
                new DataItem(
                    row.getId(),
                    row.getFieldLabel(),
                    row.getFieldValue() != null ? row.getFieldValue() : "—",
                    row.getFieldGroup() != null ? row.getFieldGroup() : "General",
                    null,
                    false))
        .toList();
  }
}
