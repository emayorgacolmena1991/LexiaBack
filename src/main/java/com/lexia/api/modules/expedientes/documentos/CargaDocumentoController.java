package com.lexia.api.modules.expedientes.documentos;

import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.ActualizarTipoRequest;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.BorradorResponse;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.CrearBorradorRequest;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.DocumentoCargadoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.DocumentoOcrResultadoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.DocumentoSubidoDTO;
import com.lexia.api.modules.ia.ocr.OcrAzureBatchService;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.IniciarProcesamientoResponse;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.PrevalidacionDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.RequisitosExpedienteDTO;
import com.lexia.api.modules.expedientes.reglas.ProductoBiessService;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.TipoActualizadoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.TipoPermitidoDTO;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.ResultadoCotejoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoService.StoredDoc;
import com.lexia.api.modules.identity.AuthorizationService;
import jakarta.validation.Valid;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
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
import com.lexia.api.modules.expedientes.reglas.ValidacionIaService;
import com.lexia.api.modules.expedientes.requisitos.ValidacionesExpedienteService;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.ValidacionesExpedienteDTO;

/**
 * Paso 2–3: carga/tipificación + disparo IA (Azure→Gemini/Claude) + prevalidación + cotejo.
 */
@RestController
@RequestMapping("/api/v1/expedientes")
public class CargaDocumentoController {

  private static final String PERMISO_LECTURA = "expedientes:caso:leer";
  private static final String PERMISO_ESCRITURA = "expedientes:caso:escribir";

  /** El MIME lo declara el cliente: fuera de estos tipos no se sirve tal cual (evita HTML activo). */
  private static final Set<String> TIPOS_VISIBLES =
      Set.of("application/pdf", "image/jpeg", "image/png", "image/tiff");

  private final CargaDocumentoService cargaDocumentoService;
  private final ValidacionIaService validacionIaService;
  private final OcrAzureBatchService ocr;
  private final ClasificacionExpedienteService clasificacionExpediente;
  private final ObjectProvider<AuthorizationService> authorization;
  private final ValidacionesExpedienteService validacionesService;

  public CargaDocumentoController(
      CargaDocumentoService cargaDocumentoService,
      ValidacionIaService validacionIaService,
      OcrAzureBatchService ocr,
      ClasificacionExpedienteService clasificacionExpediente,
      ObjectProvider<AuthorizationService> authorization,
      ValidacionesExpedienteService validacionesService) {
    this.cargaDocumentoService = cargaDocumentoService;
    this.validacionIaService = validacionIaService;
    this.ocr = ocr;
    this.clasificacionExpediente = clasificacionExpediente;
    this.authorization = authorization;
    this.validacionesService = validacionesService;
  }

  @PostMapping("/borrador")
  @ResponseStatus(HttpStatus.OK)
  public BorradorResponse crearBorrador(@Valid @RequestBody CrearBorradorRequest request) {
    return cargaDocumentoService.crearBorrador(request);
  }

  @GetMapping("/{idExpediente}/tipos-permitidos")
  public List<TipoPermitidoDTO> tiposPermitidos(@PathVariable String idExpediente) {
    return cargaDocumentoService.tiposPermitidos(idExpediente);
  }

  /** Requisitos sugeridos del borrador o expediente; id de otro tenant → 404. */
  @GetMapping("/{idExpediente}/requisitos")
  public RequisitosExpedienteDTO requisitos(@PathVariable String idExpediente) {
    requirePermission(PERMISO_LECTURA);
    RequisitosService.Resolucion r = cargaDocumentoService.requisitosAplicables(idExpediente);
    return new RequisitosExpedienteDTO(
        r.productCode(),
        r.canton(),
        r.cantonPropio(),
        r.condiciones(),
        ProductoBiessService.aItems(r),
        r.avisos());
  }

  @GetMapping("/{idExpediente}/documentos")
  public List<DocumentoCargadoDTO> listarDocumentos(@PathVariable String idExpediente) {
    return cargaDocumentoService.listarDocumentos(idExpediente);
  }

  @PostMapping(
      value = "/{idExpediente}/documentos/upload",
      consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public ResponseEntity<DocumentoSubidoDTO> subir(
      @PathVariable String idExpediente,
      @RequestParam("file") MultipartFile file,
      @RequestParam(value = "codigoTipoDocumento", required = false) String codigoTipoDocumento,
      @RequestParam(value = "observacion", required = false) String observacion) {
    requirePermission(PERMISO_ESCRITURA);
    DocumentoCargadoDTO subido =
        cargaDocumentoService.subir(idExpediente, file, codigoTipoDocumento, observacion);
    // Soporte (minuta tercero / ingresos): no entra al consolidado OCR del expediente.
    // EJ-3 dispara la revisión IA de la minuta de tercero desde CargaDocumentoService.subir.
    if (LegalDocument.esSoloSoporte(subido.codigoTipoDocumento())) {
      return ResponseEntity.status(HttpStatus.CREATED).body(DocumentoSubidoDTO.de(subido, null));
    }
    // El archivo ya quedó guardado: si el OCR falla, el upload igual responde 201 con ocrOk=false.
    Boolean ocrOk = ocr.ocrTrasSubir(idExpediente, subido.idDocumento());
    return ResponseEntity.status(HttpStatus.CREATED).body(DocumentoSubidoDTO.de(subido, ocrOk));
  }

  /** Última versión del archivo; el tenant y el expediente se validan al resolver el documento. */
  @GetMapping("/{idExpediente}/documentos/{idDocumento}/contenido")
  public ResponseEntity<byte[]> contenido(
      @PathVariable String idExpediente, @PathVariable String idDocumento) {
    requirePermission(PERMISO_LECTURA);
    StoredDoc doc = cargaDocumentoService.requireStoredDoc(idExpediente, idDocumento);
    cargaDocumentoService.registrarVista(idExpediente, doc);
    ContentDisposition disposition =
        ContentDisposition.attachment()
            .filename(doc.nombreOriginal(), StandardCharsets.UTF_8)
            .build();
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
        .contentType(tipoSeguro(doc.mimeType()))
        .body(doc.bytes());
  }

  static MediaType tipoSeguro(String mime) {
    String normalizado = mime == null ? "" : mime.trim().toLowerCase(Locale.ROOT);
    return TIPOS_VISIBLES.contains(normalizado)
        ? MediaType.parseMediaType(normalizado)
        : MediaType.APPLICATION_OCTET_STREAM;
  }

  @PatchMapping("/{idExpediente}/documentos/{idDocumento}/tipo")
  public TipoActualizadoDTO actualizarTipo(
      @PathVariable String idExpediente,
      @PathVariable String idDocumento,
      @Valid @RequestBody ActualizarTipoRequest body) {
    requirePermission(PERMISO_ESCRITURA);
    return cargaDocumentoService.actualizarTipo(idExpediente, idDocumento, body);
  }

  @DeleteMapping("/{idExpediente}/documentos/{idDocumento}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void eliminar(@PathVariable String idExpediente, @PathVariable String idDocumento) {
    requirePermission(PERMISO_ESCRITURA);
    cargaDocumentoService.eliminar(idExpediente, idDocumento);
  }

  /** AuthorizationService solo existe con lexia.auth.enabled=true. */
  private void requirePermission(String permiso) {
    authorization.ifAvailable(service -> service.requirePermission(permiso));
  }

  @PostMapping("/{idExpediente}/iniciar-procesamiento")
  public IniciarProcesamientoResponse iniciarProcesamiento(@PathVariable String idExpediente) {
    return cargaDocumentoService.iniciarProcesamiento(idExpediente);
  }

  /** Alias del algoritmo (mismo efecto que iniciar-procesamiento). */
  @PostMapping("/{idExpediente}/procesar-ia")
  public IniciarProcesamientoResponse procesarIa(@PathVariable String idExpediente) {
    return cargaDocumentoService.iniciarProcesamiento(idExpediente);
  }

  @GetMapping("/{idExpediente}/prevalidacion")
  public PrevalidacionDTO prevalidacion(@PathVariable String idExpediente) {
    return cargaDocumentoService.obtenerPrevalidacion(idExpediente);
  }

  /** Cotejo notarial Claude sobre OCR consolidado (Cédula↔Papeleta, Avalúo↔Historia). */
  @PostMapping("/{idExpediente}/validar-ia")
  public ResultadoCotejoDTO validarIa(@PathVariable String idExpediente) {
    return validacionIaService.validarExpediente(idExpediente);
  }

  @GetMapping("/{idExpediente}/ocr-resultados")
  public List<DocumentoOcrResultadoDTO> ocrResultados(@PathVariable String idExpediente) {
    return cargaDocumentoService.listarOcrResultados(idExpediente);
  }

  @GetMapping("/{idExpediente}/documentos/validaciones")
  public ValidacionesExpedienteDTO validaciones(@PathVariable String idExpediente) {
    requirePermission(PERMISO_LECTURA);
    return validacionesService.validaciones(idExpediente);
  }

  /**
   * Vuelve a clasificar todos los documentos con OCR (no pisa tipos {@code MANUAL}). Útil tras
   * desplegar clasificación IA o corregir expedientes legacy.
   */
  @PostMapping("/{idExpediente}/documentos/reclasificar")
  public CargaDocumentoDtos.ReclasificacionExpedienteResponse reclasificarExpediente(
      @PathVariable String idExpediente) {
    requirePermission(PERMISO_ESCRITURA);
    return clasificacionExpediente.reclasificarExpediente(idExpediente);
  }

  @PostMapping("/{idExpediente}/documentos/{idDocumento}/reclasificar")
  public CargaDocumentoDtos.ReclasificacionDocumentoItem reclasificarDocumento(
      @PathVariable String idExpediente, @PathVariable String idDocumento) {
    requirePermission(PERMISO_ESCRITURA);
    return clasificacionExpediente.reclasificarDocumento(idExpediente, idDocumento);
  }
}
