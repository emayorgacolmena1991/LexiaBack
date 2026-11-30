package com.lexia.api.modules.expedientes.caso;

import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.ActuacionItem;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.AuditoriaItem;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.CaseDetailItem;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.CaseSummaryItem;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.CaseSummaryPage;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.EscrituracionBandejaPage;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.ExcepcionItem;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.ValidacionItem;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.CreateCaseRequest;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.PromoverBorradorRequest;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.ResolveGateRequest;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.StageAdvanceRequest;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.StageRevertRequest;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.ExpedienteExtraidoDTO;
import com.lexia.api.modules.expedientes.caso.WorkspaceDtos.WorkspaceResponse;
import com.lexia.api.common.api.Descargas;
import com.lexia.api.modules.expedientes.documentos.ExpedientePdfService;
import jakarta.validation.Valid;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import com.lexia.api.modules.expedientes.documentos.DocumentExtractorService;
import com.lexia.api.modules.expedientes.ejd.EjdConnectorDispatchService;

@RestController
@RequestMapping("/api/v1/expedientes")
public class ExpedienteController {

  private final DocumentExtractorService extractorService;
  private final CaseService caseService;
  private final WorkspaceService workspaceService;
  private final CaseStageTransitionService stageTransitionService;
  private final CaseGateResolutionService gateResolutionService;
  private final EjdConnectorDispatchService connectorDispatch;
  private final CaseExceptionResolutionService exceptionResolutionService;
  private final BorradorPromocionService promocion;
  private final ExpedienteSeguimientoService seguimiento;
  private final EstatusProcesoService estatusProceso;
  private final com.lexia.api.modules.expedientes.documentos.ExpedientePdfService expedientePdf;

  public ExpedienteController(
      DocumentExtractorService extractorService,
      @org.springframework.beans.factory.annotation.Autowired(required = false) CaseService caseService,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          WorkspaceService workspaceService,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          CaseStageTransitionService stageTransitionService,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          CaseGateResolutionService gateResolutionService,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          EjdConnectorDispatchService connectorDispatch,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          CaseExceptionResolutionService exceptionResolutionService,
      BorradorPromocionService promocion,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          ExpedienteSeguimientoService seguimiento,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          EstatusProcesoService estatusProceso,
      @org.springframework.beans.factory.annotation.Autowired(required = false)
          com.lexia.api.modules.expedientes.documentos.ExpedientePdfService expedientePdf) {
    this.extractorService = extractorService;
    this.caseService = caseService;
    this.workspaceService = workspaceService;
    this.stageTransitionService = stageTransitionService;
    this.gateResolutionService = gateResolutionService;
    this.connectorDispatch = connectorDispatch;
    this.exceptionResolutionService = exceptionResolutionService;
    this.promocion = promocion;
    this.seguimiento = seguimiento;
    this.estatusProceso = estatusProceso;
    this.expedientePdf = expedientePdf;
  }

  @PostMapping("/{id}/exceptions/{exceptionId}/resolve")
  public ResponseEntity<WorkspaceResponse> resolveException(
      @PathVariable UUID id,
      @PathVariable UUID exceptionId,
      @Valid @RequestBody ExpedienteDtos.ResolveExceptionRequest request) {
    if (exceptionResolutionService == null || workspaceService == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }
    exceptionResolutionService.resolve(id, exceptionId, request);
    return ResponseEntity.ok(workspaceService.getWorkspace(id));
  }

  @PostMapping("/{id}/integrations/{connectorCode}/invoke")
  public ResponseEntity<WorkspaceResponse> invokeConnector(
      @PathVariable UUID id, @PathVariable String connectorCode) {
    if (connectorDispatch == null || workspaceService == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }
    connectorDispatch.invokeManually(id, connectorCode);
    return ResponseEntity.ok(workspaceService.getWorkspace(id));
  }

  @PostMapping(value = "/procesar-documentos", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<ExpedienteExtraidoDTO> procesarDocumentos(
      @RequestParam("archivos") List<MultipartFile> archivos) {
    if (archivos == null || archivos.isEmpty()) {
      return ResponseEntity.badRequest().build();
    }
    return ResponseEntity.ok(extractorService.extraerInformacion(archivos));
  }

  @GetMapping("/escrituracion")
  public EscrituracionBandejaPage listarEscrituracion(
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size,
      @RequestParam(required = false) String search,
      @RequestParam(required = false) String estado) {
    if (caseService == null) {
      return EscrituracionBandejaPage.empty(page, size);
    }
    return caseService.bandeja(search, estado, page, size);
  }

  /** Excel de las filas que la bandeja muestra con sus filtros (ids en el orden de la grilla). */
  @PostMapping(
      value = "/escrituracion/export",
      produces = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
  public ResponseEntity<byte[]> exportarEscrituracion(@RequestBody ExportarBandejaBody body) {
    if (caseService == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }
    byte[] archivo = caseService.exportarBandeja(body == null ? null : body.ids());
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            Descargas.adjunto(BandejaExcel.nombreArchivo(java.time.LocalDate.now(CaseService.ZONA_BUFETE))))
        .body(archivo);
  }

  /** Expedientes activos del tenant con ese número (para avisar antes o después de guardarlo). */
  @GetMapping("/numero-instancia/repetidos")
  public CaseService.NumeroRepetido numeroRepetido(
      @RequestParam String numero, @RequestParam(required = false) UUID excluir) {
    if (caseService == null) {
      return new CaseService.NumeroRepetido(0, List.of());
    }
    return caseService.numeroInstanciaRepetido(numero, excluir);
  }

  @PatchMapping("/{id}/numero-instancia")
  public CaseDetailItem numeroInstancia(@PathVariable UUID id, @RequestBody MapNumero body) {
    if (caseService == null) {
      return null;
    }
    return caseService.actualizarNumeroInstancia(id, body == null ? null : body.numero());
  }

  @GetMapping("/{id}/estatus")
  public List<EstatusProcesoService.Registro> estatus(@PathVariable UUID id) {
    return estatusProceso == null ? List.of() : estatusProceso.listar(id);
  }

  @PostMapping("/{id}/estatus")
  public EstatusProcesoService.Registro guardarEstatus(
      @PathVariable UUID id, @RequestBody EstatusBody body) {
    if (estatusProceso == null) {
      return null;
    }
    return estatusProceso.registrar(
        id, body == null ? null : body.etapaCodigo(), body == null ? null : body.texto());
  }

  /** PDF unido del expediente; los nombres omitidos van en {@value #HEADER_OMITIDOS} (URL-encoded, por coma). */
  @GetMapping(value = "/{id}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
  public ResponseEntity<byte[]> pdf(@PathVariable UUID id) {
    if (expedientePdf == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }
    ExpedientePdfService.PdfExpediente pdf = expedientePdf.unir(id);
    String omitidos =
        pdf.omitidos().stream()
            .map(nombre -> URLEncoder.encode(nombre, StandardCharsets.UTF_8))
            .collect(Collectors.joining(","));
    return ResponseEntity.ok()
        .contentType(MediaType.APPLICATION_PDF)
        .header(HttpHeaders.CONTENT_DISPOSITION, Descargas.adjunto("expediente-" + pdf.codigo() + ".pdf"))
        .header("X-Content-Type-Options", "nosniff")
        .header(HEADER_OMITIDOS, omitidos)
        .body(pdf.pdf());
  }

  public static final String HEADER_OMITIDOS = "X-Pdf-Omitidos";

  public record ExportarBandejaBody(List<UUID> ids) {}

  public record MapNumero(String numero) {}

  public record EstatusBody(String etapaCodigo, String texto) {}

  @GetMapping("/{id}/validaciones")
  public List<ValidacionItem> validaciones(@PathVariable UUID id) {
    return seguimiento == null ? List.of() : seguimiento.validaciones(id);
  }

  @GetMapping("/{id}/excepciones")
  public List<ExcepcionItem> excepciones(@PathVariable UUID id) {
    return seguimiento == null ? List.of() : seguimiento.excepciones(id);
  }

  @GetMapping("/{id}/actuaciones")
  public List<ActuacionItem> actuaciones(@PathVariable UUID id) {
    return seguimiento == null ? List.of() : seguimiento.actuaciones(id);
  }

  @GetMapping("/{id}/auditoria")
  public List<AuditoriaItem> auditoria(@PathVariable UUID id) {
    return seguimiento == null ? List.of() : seguimiento.auditoria(id);
  }

  /** Bandeja unificada del tenant (todas las verticales). Paginado opcional vía query. */
  @GetMapping
  public Object listCases(
      @RequestParam(required = false) Integer page,
      @RequestParam(required = false) Integer size,
      @RequestParam(required = false) String search,
      @RequestParam(required = false) String estado,
      @RequestParam(required = false) String vertical,
      @RequestParam(required = false) String responsable,
      @RequestParam(required = false) String prioridad,
      @RequestParam(required = false) String desde,
      @RequestParam(required = false) String hasta,
      @RequestParam(required = false) String etapa,
      @RequestParam(required = false) Boolean soloMios) {
    if (caseService == null) {
      return page == null && size == null
          ? List.<CaseSummaryItem>of()
          : CaseSummaryPage.empty(page == null ? 0 : page, size == null ? 20 : size);
    }
    if (search != null
        || estado != null
        || vertical != null
        || responsable != null
        || prioridad != null
        || desde != null
        || hasta != null
        || etapa != null
        || soloMios != null
        || page != null
        || size != null) {
      int safePage = page == null ? 0 : page;
      int safeSize = size == null ? 20 : size;
      return caseService.listCasesPage(
          search, estado, vertical, responsable, prioridad, desde, hasta, etapa, soloMios, safePage, safeSize);
    }
    return caseService.listCases();
  }

  @GetMapping("/{id}")
  public ResponseEntity<CaseDetailItem> getCase(@PathVariable String id) {
    if (caseService == null) {
      return ResponseEntity.notFound().build();
    }
    return ResponseEntity.ok(caseService.getCase(id));
  }

  @GetMapping("/{id}/workspace")
  public ResponseEntity<WorkspaceResponse> getWorkspace(@PathVariable UUID id) {
    if (workspaceService == null) {
      return ResponseEntity.notFound().build();
    }
    return ResponseEntity.ok(workspaceService.getWorkspace(id));
  }

  @PostMapping("/{id}/gates/{gateId}/resolve")
  public ResponseEntity<WorkspaceResponse> resolveGate(
      @PathVariable UUID id,
      @PathVariable UUID gateId,
      @Valid @RequestBody ResolveGateRequest request) {
    if (gateResolutionService == null || workspaceService == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }
    gateResolutionService.resolve(id, gateId, request);
    return ResponseEntity.ok(workspaceService.getWorkspace(id));
  }

  @PostMapping("/{id}/stages/advance")
  public ResponseEntity<WorkspaceResponse> advanceStage(
      @PathVariable UUID id, @Valid @RequestBody(required = false) StageAdvanceRequest request) {
    if (stageTransitionService == null || workspaceService == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }
    UUID oficial = promocion.asegurarExpediente(id);
    stageTransitionService.advance(oficial, request == null ? new StageAdvanceRequest(null, null) : request);
    return ResponseEntity.ok(workspaceService.getWorkspace(oficial));
  }

  @PostMapping("/{id}/stages/revert")
  public ResponseEntity<WorkspaceResponse> revertStage(
      @PathVariable UUID id, @Valid @RequestBody StageRevertRequest request) {
    if (stageTransitionService == null || workspaceService == null) {
      return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).build();
    }
    stageTransitionService.revert(id, request);
    return ResponseEntity.ok(workspaceService.getWorkspace(id));
  }

  @PostMapping("/promover-borrador")
  public CaseDetailItem promoverBorrador(@Valid @RequestBody PromoverBorradorRequest request) {
    return promocion.promover(request);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public CaseDetailItem createCase(@Valid @RequestBody CreateCaseRequest request) {
    if (caseService == null) {
      throw new IllegalStateException("Persistencia de expedientes no disponible.");
    }
    return caseService.createCase(request);
  }
}
