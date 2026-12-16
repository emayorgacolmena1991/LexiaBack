package com.lexia.api.modules.expedientes.escrituracion.secuencial;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.expedientes.caso.BorradorPromocionService;
import com.lexia.api.modules.expedientes.caso.CaseStage;
import com.lexia.api.modules.expedientes.caso.LegalCase;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.expedientes.documentos.ExtractedData;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import com.lexia.api.modules.expedientes.caso.CaseStageRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.EstadoEscrituracion;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.EstadoMinutaBorrador;
import com.lexia.api.modules.expedientes.escrituracion.core.MinutaDraft;
import com.lexia.api.modules.expedientes.escrituracion.core.MinutaDraftRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.ObservacionesPorDocumento;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleObservation;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleObservationRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleStudyRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.TitleStudyRepository.EstudioResumen;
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
import com.lexia.api.modules.notary.NotaryRemision;
import com.lexia.api.modules.notary.NotaryRemisionRepository;
import com.lexia.api.modules.notary.NotaryTenantProfile;
import com.lexia.api.modules.notary.NotaryTenantProfileRepository;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.MinutaBandejaItem;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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

  /** Resumen de la fila de escrituración: etapa, flujo de la pestaña y remisión/minutas. */
  public record ResumenEscrituracion(
      EtapaOperativa etapa,
      String flujo,
      UUID remisionId,
      String notariaNombre,
      List<MinutaBandejaItem> minutas) {}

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
  private final NotaryTenantProfileRepository profiles;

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
      BorradorPromocionService promocion,
      NotaryTenantProfileRepository profiles) {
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
    this.profiles = profiles;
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
  public EtapaOperativa etapaOperativa(LegalCase legalCase, UUID tenantId) {
    return etapasOperativasDeCasos(List.of(legalCase), tenantId).get(legalCase.getId());
  }

  /**
   * Etapa operativa y paso del wizard de un expediente en una sola pasada de consultas. Mismas
   * reglas que etapaOperativa y estadoFlujo(caseId).wizardStep(); no calcula el resto del estado.
   */
  @Transactional(readOnly = true)
  public EtapaYWizard etapaYWizard(
      LegalCase legalCase, UUID tenantId, List<ExtractedData> extraidos) {
    authorization.requirePermission("expedientes:caso:leer");
    Lote lote = cargarLote(List.of(legalCase), tenantId);
    UUID caseId = legalCase.getId();
    WritingFile file = lote.filePorCaso().get(caseId);
    boolean hasDraft = hasDraft(lote, file);
    boolean hasEstudio = hasEstudio(lote, file);
    boolean hasProducto = hasProducto(legalCase, file);
    ProcessStageDef stage = lote.stagePorCaso().get(caseId);
    EtapaOperativa etapa =
        decidirEtapa(
            lote.remisionesPorCaso().containsKey(caseId),
            stage,
            defsDe(lote, legalCase),
            hasDraft,
            hasEstudio,
            hasProducto);
    int wizard =
        wizardStep(
            stage == null ? null : stage.getCode(),
            stage == null ? 1 : Math.max(stage.getSortOrder(), 1),
            hasDraft,
            hasEstudio,
            hasDatos(datosDe(extraidos)),
            hasProducto);
    return new EtapaYWizard(etapa, wizard);
  }

  /** Etapa operativa por id de expediente del tenant (una consulta por tabla, no por caso). */
  @Transactional(readOnly = true)
  public Map<UUID, EtapaOperativa> etapasOperativas(Collection<UUID> caseIds, UUID tenantId) {
    if (caseIds == null || caseIds.isEmpty()) {
      return Map.of();
    }
    return etapasOperativasDeCasos(
        legalCases.findByIdInAndTenantIdAndDeletedAtIsNull(caseIds, tenantId), tenantId);
  }

  /** Igual que {@link #etapasOperativas} pero para expedientes ya cargados (no relee la tabla). */
  @Transactional(readOnly = true)
  public Map<UUID, EtapaOperativa> etapasOperativasDeCasos(
      Collection<LegalCase> casos, UUID tenantId) {
    if (casos.isEmpty()) {
      return Map.of();
    }
    Lote lote = cargarLote(casos, tenantId);
    Map<UUID, EtapaOperativa> out = new HashMap<>();
    for (LegalCase legalCase : casos) {
      UUID caseId = legalCase.getId();
      WritingFile file = lote.filePorCaso().get(caseId);
      out.put(
          caseId,
          decidirEtapa(
              lote.remisionesPorCaso().containsKey(caseId),
              lote.stagePorCaso().get(caseId),
              defsDe(lote, legalCase),
              hasDraft(lote, file),
              hasEstudio(lote, file),
              hasProducto(legalCase, file)));
    }
    return out;
  }

  /**
   * Etapa, flujo de la bandeja, remisión y minutas generadas por expediente. Mismas reglas que el
   * front tenía en flujoDe, con los datos del lote: sin consultas por fila.
   */
  @Transactional(readOnly = true)
  public Map<UUID, ResumenEscrituracion> resumenesEscrituracion(
      Collection<LegalCase> casos, UUID tenantId) {
    if (casos.isEmpty()) {
      return Map.of();
    }
    Lote lote = cargarLote(casos, tenantId);
    List<UUID> ids = casos.stream().map(LegalCase::getId).toList();
    Set<UUID> conDatos = new HashSet<>(extractedData.findCaseIdsConDatos(tenantId, ids));
    List<UUID> ultimosEstudios =
        lote.studiesPorFile().values().stream().filter(l -> !l.isEmpty()).map(l -> l.get(0).getId()).toList();
    Set<UUID> conAbiertas =
        ultimosEstudios.isEmpty()
            ? Set.of()
            : new HashSet<>(titleObservations.findTitleStudyIdsConObservacionesAbiertas(tenantId, ultimosEstudios));
    boolean puedeVerRemision = puedeLeerRemisiones();
    Map<UUID, NotaryRemision> ultimaRemision = new HashMap<>();
    if (puedeVerRemision) {
      for (Map.Entry<UUID, List<NotaryRemision>> e : lote.remisionesPorCaso().entrySet()) {
        ultimaRemision.put(e.getKey(), e.getValue().get(0));
      }
    }
    Map<UUID, String> nombresNotaria = nombresDeNotarias(ultimaRemision.values());

    Map<UUID, ResumenEscrituracion> out = new HashMap<>();
    for (LegalCase legalCase : casos) {
      UUID caseId = legalCase.getId();
      WritingFile file = lote.filePorCaso().get(caseId);
      boolean hasDraft = hasDraft(lote, file);
      boolean hasEstudio = hasEstudio(lote, file);
      boolean hasProducto = hasProducto(legalCase, file);
      ProcessStageDef stage = lote.stagePorCaso().get(caseId);
      int wizard =
          wizardStep(
              stage == null ? null : stage.getCode(),
              stage == null ? 1 : Math.max(stage.getSortOrder(), 1),
              hasDraft,
              hasEstudio,
              conDatos.contains(caseId),
              hasProducto);
      EtapaOperativa etapa =
          decidirEtapa(
              lote.remisionesPorCaso().containsKey(caseId),
              stage,
              defsDe(lote, legalCase),
              hasDraft,
              hasEstudio,
              hasProducto);

      NotaryRemision remision = ultimaRemision.get(caseId);
      String remisionEstado = remision == null ? null : remision.getEstado();
      boolean notaria =
          remisionEstado != null
              && !remisionEstado.isEmpty()
              && !"DEVUELTO_AL_BUFETE".equals(remisionEstado);
      String regularizacion = file == null ? null : file.getEstadoRegularizacion();
      boolean regularizando =
          regularizacion != null && !regularizacion.isEmpty() && !"PROCESO_REGULAR".equals(regularizacion);
      boolean observacionesAbiertas =
          hasEstudio && conAbiertas.contains(lote.studiesPorFile().get(file.getId()).get(0).getId());

      String flujo;
      if (notaria) {
        flujo = "notaria";
      } else if (hasDraft || wizard >= 5) {
        flujo = "minutas";
      } else if (regularizando || observacionesAbiertas) {
        flujo = "subsanacion";
      } else if (wizard >= 3) {
        flujo = "estudio";
      } else {
        flujo = "recepcion";
      }

      List<MinutaBandejaItem> minutas =
          hasDraft
              ? lote.draftsPorFile().get(file.getId()).stream()
                  .filter(ExpedienteEstadoService::esGenerada)
                  .map(d -> new MinutaBandejaItem(d.getId(), d.getTemplateKind()))
                  .toList()
              : List.of();
      out.put(
          caseId,
          new ResumenEscrituracion(
              etapa,
              flujo,
              remision == null ? null : remision.getId(),
              remision == null ? "" : nombresNotaria.getOrDefault(remision.getNotaryTenantId(), ""),
              minutas));
    }
    return out;
  }

  /** Mismo permiso que la lectura de remisiones del bufete (exigirLecturaDelBufete). */
  private boolean puedeLeerRemisiones() {
    return authorization.hasPermission("escrituracion:notaria:asignar")
        || authorization.hasPermission("notaria:remision:leer")
        || authorization.hasPermission("escrituracion:notaria:enviar");
  }

  private Map<UUID, String> nombresDeNotarias(Collection<NotaryRemision> remisiones) {
    List<UUID> notarias =
        remisiones.stream().map(NotaryRemision::getNotaryTenantId).filter(Objects::nonNull).distinct().toList();
    Map<UUID, String> out = new HashMap<>();
    if (!notarias.isEmpty()) {
      for (NotaryTenantProfile perfil : profiles.findAllById(notarias)) {
        out.put(perfil.getTenantId(), perfil.getOfficialName());
      }
    }
    return out;
  }

  private static boolean esGenerada(MinutaDraft draft) {
    String status = draft.getStatus() == null ? "" : draft.getStatus().toUpperCase(Locale.ROOT);
    boolean descargable =
        draft.getStoragePath() != null && !draft.getStoragePath().isBlank();
    return "DRAFT_GENERATED".equals(status) || "READY".equals(status) || descargable;
  }

  private static boolean hasDraft(Lote lote, WritingFile file) {
    return file != null && !lote.draftsPorFile().getOrDefault(file.getId(), List.of()).isEmpty();
  }

  private static boolean hasEstudio(Lote lote, WritingFile file) {
    return file != null && !lote.studiesPorFile().getOrDefault(file.getId(), List.of()).isEmpty();
  }

  private static boolean hasProducto(LegalCase legalCase, WritingFile file) {
    return StringUtils.hasText(legalCase.getProductCode())
        || (file != null && StringUtils.hasText(file.getProductCode()));
  }

  private static List<ProcessStageDef> defsDe(Lote lote, LegalCase legalCase) {
    UUID proceso = legalCase.getProcessDefinitionId();
    return proceso == null ? List.of() : lote.defsPorProceso().getOrDefault(proceso, List.of());
  }

  /** Datos del lote: cada tabla se consulta una vez para todos los casos. */
  public record EtapaYWizard(EtapaOperativa etapa, int wizardStep) {}

  private record Lote(
      Map<UUID, List<NotaryRemision>> remisionesPorCaso,
      Map<UUID, ProcessStageDef> stagePorCaso,
      Map<UUID, List<ProcessStageDef>> defsPorProceso,
      Map<UUID, WritingFile> filePorCaso,
      Map<UUID, List<MinutaDraft>> draftsPorFile,
      Map<UUID, List<EstudioResumen>> studiesPorFile) {}

  private Lote cargarLote(Collection<LegalCase> casos, UUID tenantId) {
    List<UUID> ids = casos.stream().map(LegalCase::getId).toList();
    Map<UUID, List<NotaryRemision>> remisiones = new HashMap<>();
    for (NotaryRemision remision : notaryRemisiones.findByFirmTenantIdAndFirmLegalCaseIdIn(tenantId, ids)) {
      if (tenantId.equals(remision.getFirmTenantId())) {
        remisiones.computeIfAbsent(remision.getFirmLegalCaseId(), k -> new ArrayList<>()).add(remision);
      }
    }
    // Última remisión primero (emitidoEn DESC, nulos primero como Postgres).
    Comparator<NotaryRemision> porEmision =
        Comparator.comparing(NotaryRemision::getEmitidoEn, Comparator.nullsFirst(Comparator.reverseOrder()));
    remisiones.values().forEach(l -> l.sort(porEmision));

    Map<UUID, ProcessStageDef> stagePorCaso = stagesDeCasos(casos, tenantId);

    List<UUID> procesos =
        casos.stream().map(LegalCase::getProcessDefinitionId).filter(Objects::nonNull).distinct().toList();
    Map<UUID, List<ProcessStageDef>> defsPorProceso = new HashMap<>();
    if (!procesos.isEmpty()) {
      for (ProcessStageDef def :
          stageDefs.findByProcessDefinitionIdInAndTenantIdOrderBySortOrderAsc(procesos, tenantId)) {
        defsPorProceso.computeIfAbsent(def.getProcessDefinitionId(), k -> new ArrayList<>()).add(def);
      }
    }

    List<WritingFile> files = writingFiles.findByCaseIdInAndTenantIdAndDeletedAtIsNull(ids, tenantId);
    Map<UUID, WritingFile> filePorCaso = new HashMap<>();
    for (WritingFile file : files) {
      filePorCaso.putIfAbsent(file.getCaseId(), file);
    }
    List<UUID> fileIds = files.stream().map(WritingFile::getId).toList();
    Map<UUID, List<MinutaDraft>> drafts = new HashMap<>();
    Map<UUID, List<EstudioResumen>> studies = new HashMap<>();
    if (!fileIds.isEmpty()) {
      for (MinutaDraft draft :
          minutaDrafts.findByWritingFileIdInAndTenantIdOrderByCreatedAtAsc(fileIds, tenantId)) {
        drafts.computeIfAbsent(draft.getWritingFileId(), k -> new ArrayList<>()).add(draft);
      }
      for (EstudioResumen study : titleStudies.findByWritingFileIdInAndTenantId(fileIds, tenantId)) {
        studies.computeIfAbsent(study.getWritingFileId(), k -> new ArrayList<>()).add(study);
      }
      // Último estudio primero (createdAt DESC).
      Comparator<EstudioResumen> porFecha =
          Comparator.comparing(EstudioResumen::getCreatedAt, Comparator.nullsFirst(Comparator.reverseOrder()));
      studies.values().forEach(l -> l.sort(porFecha));
    }
    return new Lote(remisiones, stagePorCaso, defsPorProceso, filePorCaso, drafts, studies);
  }

  private Map<UUID, ProcessStageDef> stagesDeCasos(Collection<LegalCase> casos, UUID tenantId) {
    List<UUID> stageIds =
        casos.stream().map(LegalCase::getCurrentStageId).filter(Objects::nonNull).distinct().toList();
    if (stageIds.isEmpty()) {
      return Map.of();
    }
    Map<UUID, UUID> defIdPorStage = new HashMap<>();
    for (CaseStage stage : caseStages.findByIdInAndTenantId(stageIds, tenantId)) {
      defIdPorStage.put(stage.getId(), stage.getStageDefId());
    }
    List<UUID> defIds = defIdPorStage.values().stream().filter(Objects::nonNull).distinct().toList();
    Map<UUID, ProcessStageDef> defs = new HashMap<>();
    if (!defIds.isEmpty()) {
      for (ProcessStageDef def : stageDefs.findAllById(defIds)) {
        defs.put(def.getId(), def);
      }
    }
    Map<UUID, ProcessStageDef> out = new HashMap<>();
    for (LegalCase legalCase : casos) {
      UUID defId = defIdPorStage.get(legalCase.getCurrentStageId());
      if (defId != null && defs.containsKey(defId)) {
        out.put(legalCase.getId(), defs.get(defId));
      }
    }
    return out;
  }

  /**
   * Regla única de etapa operativa: la usan el caso individual y el lote. Solo decide con datos ya
   * cargados; no consulta nada.
   */
  static EtapaOperativa decidirEtapa(
      boolean conRemision,
      ProcessStageDef stage,
      List<ProcessStageDef> defsDelProceso,
      boolean hasDraft,
      boolean hasEstudio,
      boolean hasProducto) {
    if (conRemision) {
      return new EtapaOperativa("notary", "Notaría");
    }
    String etapaCodigo = stage == null ? "e1" : stage.getCode();
    int etapaIndex = stage == null ? 1 : Math.max(stage.getSortOrder(), 1);

    int wizard = wizardStep(etapaCodigo, etapaIndex, hasDraft, hasEstudio, false, hasProducto);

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
      label = etiquetaPorCodigo(defsDelProceso, effectiveCode, stage);
    }
    return new EtapaOperativa(effectiveCode.toLowerCase(Locale.ROOT), label);
  }

  private static String etiquetaPorCodigo(
      List<ProcessStageDef> defs, String code, ProcessStageDef currentFallback) {
    for (ProcessStageDef def : defs) {
      if (code.equalsIgnoreCase(def.getCode())) {
        return def.getLabel();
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
    return datosDe(extractedData.findByCaseIdAndTenantIdOrderByFieldLabelAsc(caseId, tenantId));
  }

  /** Mismo mapeo que loadDatos, sobre filas ya cargadas. */
  private static DatosExtraidos datosDe(List<ExtractedData> rows) {
    Map<String, String> values = new LinkedHashMap<>();
    for (ExtractedData row : rows) {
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
