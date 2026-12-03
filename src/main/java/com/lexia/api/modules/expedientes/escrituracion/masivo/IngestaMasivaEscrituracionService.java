package com.lexia.api.modules.expedientes.escrituracion.masivo;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.annotation.JsonAutoDetect;
import jakarta.persistence.EntityManager;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import org.hibernate.Session;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.expedientes.documentos.SeparadorPdf;
import com.lexia.api.modules.identity.AuditEvent;
import com.lexia.api.modules.identity.AuditEventRepository;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.caso.BorradorPromocionService;
import com.lexia.api.modules.expedientes.comparecientes.ComparecientesService;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.CaseDetailItem;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.PromoverBorradorRequest;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.ActualizarTipoRequest;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.DocumentoCargadoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.DocumentoOcrResultadoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.TipoPermitidoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoService;
import com.lexia.api.modules.expedientes.documentos.DocumentoTextoOcr;
import com.lexia.api.modules.expedientes.documentos.DocumentoTextoOcrRepository;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoService.StoredDoc;
import com.lexia.api.modules.expedientes.documentos.CaseDocumentoStore;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorradorStore;
import com.lexia.api.modules.expedientes.documentos.IngestionMode;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.CrearBorradorRequest;
import com.lexia.api.modules.expedientes.escrituracion.core.IaAnalysisDtos.AnalysisRequestDTO;
import com.lexia.api.modules.expedientes.escrituracion.core.IaAnalysisService;
import com.lexia.api.modules.expedientes.escrituracion.core.ProcesarExpedienteCompletoResult;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaDtos.ArchivoStatus;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaDtos.AsignacionArchivo;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaDtos.AsignacionesPayload;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaDtos.CrearLoteRequest;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaDtos.ExpedienteEnLoteDto;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaDtos.FilaRequest;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaDtos.FilaStatus;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaJobWorker.ProcesarDocumento;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaJobWorker.ProcesarIaExpediente;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaDtos.LoteListItemDto;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaDtos.LoteStatus;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaDtos.LotesPageDto;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaDtos.ResumenLote;
import com.lexia.api.modules.expedientes.escrituracion.masivo.JobRepository.JobsEnCola;
import com.lexia.api.modules.expedientes.reglas.ProductoBiessService;
import com.lexia.api.modules.expedientes.coactivas.jobs.BatchEventPublisherService;
import com.lexia.api.modules.ia.ProveedorIaAlertasService;
import com.lexia.api.modules.ia.ProveedorIaErrores;
import com.lexia.api.modules.expedientes.documentos.ClasificacionDocumentoService;
import com.lexia.api.modules.expedientes.documentos.ClasificacionDocumentoService.Modo;
import com.lexia.api.modules.expedientes.documentos.ClasificacionExpedienteService;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.ReclasificacionDocumentoItem;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.ReclasificacionExpedienteResponse;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaDtos.ReclasificacionLoteFila;
import com.lexia.api.modules.expedientes.escrituracion.masivo.IngestaMasivaDtos.ReclasificacionLoteResponse;
import com.lexia.api.modules.ia.ocr.LayoutExtractResult;
import com.lexia.api.modules.ia.ocr.OcrAzureBatchService;
import com.lexia.api.modules.tenancy.TenantContext;
import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * Lote de escrituración: crea N expedientes, sube archivos ya clasificados, corre OCR y
 * semáforo, y dispara el estudio IA. Reutiliza borrador, promoción, carga, Azure y analizar-ia.
 */
@Service
public class IngestaMasivaEscrituracionService {

  private static final Logger LOG = LoggerFactory.getLogger(IngestaMasivaEscrituracionService.class);
  private static final int MAX_FILAS = 30;
  private static final int TEXTO_PREVIEW = 1500;
  /** Validar un expediente (pasar a verde) exige motivo de al menos este largo. */
  static final int MOTIVO_VALIDACION_MIN = 10;

  private final CargaDocumentoService carga;
  private final CaseDocumentoStore casos;
  private final ExpedienteBorradorStore borradores;
  private final BorradorPromocionService promocion;
  private final OcrAzureBatchService ocr;
  private final ClasificacionDocumentoService clasificador;
  private final ClasificacionExpedienteService clasificacionExpediente;
  private final IaAnalysisService ia;
  private final ProductoBiessService productos;
  private final JobRepository jobs;
  private final DocumentoTextoOcrRepository textoOcr;
  private final ObjectMapper objectMapper;
  private final EntityManager entityManager;
  private final TransactionTemplate tx;
  private final ProveedorIaAlertasService proveedorIaAlertas;
  private final BatchEventPublisherService ssePublisher;
  private final IngestaLoteNotificacionService loteNotificaciones;
  private final AuditEventRepository auditEvents;
  private final ComparecientesService comparecientes;
  /** Al cerrar el OCR de una fila se encola su IA (lexia.ingesta.encadenar-ia). */
  private final boolean encadenarIa;

  /** Cada job lo corre la instancia que lo encoló: los archivos están en su disco local. */
  @Value("${lexia.worker.id}")
  private String workerId;

  public IngestaMasivaEscrituracionService(
      CargaDocumentoService carga,
      CaseDocumentoStore casos,
      ExpedienteBorradorStore borradores,
      BorradorPromocionService promocion,
      OcrAzureBatchService ocr,
      ClasificacionDocumentoService clasificador,
      ClasificacionExpedienteService clasificacionExpediente,
      IaAnalysisService ia,
      ProductoBiessService productos,
      JobRepository jobs,
      DocumentoTextoOcrRepository textoOcr,
      ObjectMapper objectMapper,
      EntityManager entityManager,
      PlatformTransactionManager transactionManager,
      ProveedorIaAlertasService proveedorIaAlertas,
      BatchEventPublisherService ssePublisher,
      IngestaLoteNotificacionService loteNotificaciones,
      AuditEventRepository auditEvents,
      ComparecientesService comparecientes,
      @org.springframework.beans.factory.annotation.Value("${lexia.ingesta.encadenar-ia:true}")
          boolean encadenarIa) {
    this.encadenarIa = encadenarIa;
    this.auditEvents = auditEvents;
    this.comparecientes = comparecientes;
    this.carga = carga;
    this.casos = casos;
    this.borradores = borradores;
    this.promocion = promocion;
    this.ocr = ocr;
    this.clasificador = clasificador;
    this.clasificacionExpediente = clasificacionExpediente;
    this.ia = ia;
    this.productos = productos;
    this.jobs = jobs;
    this.textoOcr = textoOcr;
    this.objectMapper = objectMapper;
    this.entityManager = entityManager;
    this.tx = new TransactionTemplate(transactionManager);
    this.proveedorIaAlertas = proveedorIaAlertas;
    this.ssePublisher = ssePublisher;
    this.loteNotificaciones = loteNotificaciones;
  }

  public String workerId() {
    return workerId;
  }

  public LoteStatus crear(CrearLoteRequest request) {
    AuthPrincipal principal = AuthContext.require();
    if (request == null || request.filas() == null || request.filas().isEmpty()) {
      throw ApiException.badRequest("El lote no tiene filas.");
    }
    if (request.filas().size() > MAX_FILAS) {
      throw ApiException.badRequest("El lote admite hasta " + MAX_FILAS + " filas.");
    }
    Set<String> ids = new LinkedHashSet<>();
    Lote lote = new Lote(UUID.randomUUID(), principal.tenantId());
    for (FilaRequest fila : request.filas()) {
      if (!ids.add(fila.clientRowId().trim())) {
        throw ApiException.badRequest("clientRowId repetido: " + fila.clientRowId());
      }
      lote.filas.add(crearFila(principal, fila));
    }
    lote.fase = "CREADO";
    lote.producto = valorComun(request.filas().stream().map(FilaRequest::productCode).toList());
    lote.canton = valorComun(request.filas().stream().map(FilaRequest::canton).toList());
    persistir(lote);
    LOG.info("ingesta-masiva lote={} filas={} tenant={}", lote.id, lote.filas.size(), principal.tenantId());
    return snapshot(lote);
  }

  public LoteStatus subir(UUID batchId, AsignacionesPayload payload, List<MultipartFile> files) {
    Lote lote = require(batchId);
    AuthPrincipal principal = AuthContext.require();
    List<AsignacionArchivo> asignaciones = payload == null ? List.of() : payload.archivos();
    List<MultipartFile> binarios = files == null ? List.of() : files;
    if (asignaciones.isEmpty() || asignaciones.size() != binarios.size()) {
      throw ApiException.badRequest("Cada archivo debe traer su asignación (clientRowId y tipo).");
    }
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    boolean huboCambios = false;
    String productoLote = lote.producto;
    String cantonLote = lote.canton;
    LOG.info("Iniciando carga de archivos. Total: {}", binarios.size());
    for (int i = 0; i < asignaciones.size(); i++) {
      AsignacionArchivo asignacion = asignaciones.get(i);
      MultipartFile file = binarios.get(i);
      Fila fila = fila(lote, asignacion.clientRowId());
      if (file == null || file.isEmpty()) {
        LOG.warn(
            "Archivo vacío ignorado en fila {} nombre={}",
            fila.clientRowId,
            file != null ? file.getOriginalFilename() : null);
        huboCambios |=
            mutarFila(
                lote.id,
                tenant,
                fila.clientRowId,
                actual -> {
                  actual.ocrEstado = "ERROR";
                  actual.semaforo = "ROJO";
                  actual.observaciones = "Archivo corrupto o vacío. Reemplazar.";
                  return true;
                });
        continue;
      }
      try {
        exigirBorrador(fila, asignacion.borradorId());
        String sesion = exigirExpediente(fila);
        String tipo = tipoDe(fila, asignacion.tipoDocumento(), file.getOriginalFilename());
        DocumentoCargadoDTO doc = carga.subir(sesion, file);
        if (!IngestionMode.FISICO_ESCANEADO.name().equals(fila.ingestionMode)) {
          // OTRO lleva la descripción del usuario: va como tipo manual (la heurística no la guarda).
          if (com.lexia.api.modules.expedientes.documentos.LegalDocument.TIPO_OTRO.equals(tipo)) {
            carga.actualizarTipo(
                sesion, doc.idDocumento(), new ActualizarTipoRequest(tipo, asignacion.descripcion()));
          } else {
            carga.asignarTipoHeuristico(sesion, doc.idDocumento(), tipo);
          }
        }
        Archivo archivo = Archivo.nuevo(doc.idDocumento(), doc.nombreOriginal(), tipo);
        medir(archivo, carga.requireStoredDoc(sesion, doc.idDocumento()).bytes());
        huboCambios |=
            mutarFila(
                lote.id,
                tenant,
                fila.clientRowId,
                actual -> {
                  actual.archivos.add(archivo);
                  if (!"ERROR".equals(actual.ocrEstado)) {
                    actual.ocrEstado = "PENDIENTE";
                    actual.semaforo = "GRIS";
                    actual.iaEstado = "PENDIENTE";
                    actual.observaciones = null;
                  }
                  return true;
                });
        if (!StringUtils.hasText(productoLote)) {
          productoLote = fila.productCode;
          cantonLote = fila.canton;
        }
      } catch (Exception e) {
        String detalle =
            e instanceof RuntimeException re ? mensaje(re) : e.getMessage();
        if (!StringUtils.hasText(detalle)) {
          detalle = e.getClass().getSimpleName();
        }
        LOG.error("Fallo al procesar archivo en fila {}", fila.clientRowId, e);
        String nombre =
            file != null && StringUtils.hasText(file.getOriginalFilename())
                ? file.getOriginalFilename()
                : "archivo";
        String tipoFallo =
            StringUtils.hasText(asignacion.tipoDocumento())
                ? asignacion.tipoDocumento().trim()
                : "DOCUMENTO";
        final String nombreFinal = nombre;
        final String tipoFalloFinal = tipoFallo;
        final String detalleFinal = detalle;
        huboCambios |=
            mutarFila(
                lote.id,
                tenant,
                fila.clientRowId,
                actual -> {
                  Archivo fallido = Archivo.nuevo("upload-error-" + UUID.randomUUID(), nombreFinal, tipoFalloFinal);
                  fallido.fallo(detalleFinal);
                  actual.archivos.add(fallido);
                  actual.ocrEstado = "ERROR";
                  actual.semaforo = "ROJO";
                  actual.iaEstado = "ERROR";
                  actual.observaciones = detalleFinal;
                  return true;
                });
      }
    }
    if (huboCambios) {
      String fase = "ARCHIVOS";
      boolean persistirProducto =
          !StringUtils.hasText(lote.producto) && StringUtils.hasText(productoLote);
      synchronized (lote) {
        lote.fase = fase;
        if (persistirProducto) {
          lote.producto = productoLote;
          lote.canton = cantonLote;
        }
      }
      actualizarContadoresLote(lote.id, tenant, fase);
      if (persistirProducto) {
        final String producto = productoLote;
        final String canton = cantonLote;
        tx.executeWithoutResult(
            status ->
                entityManager
                    .unwrap(Session.class)
                    .doWork(
                        connection -> {
                          aplicarTenant(connection, tenant);
                          try (PreparedStatement update =
                              connection.prepareStatement(
                                  """
                                  UPDATE app.ingesta_lote SET producto = ?, canton = ?
                                   WHERE id = ? AND tenant_id = ?
                                  """)) {
                            update.setString(1, producto);
                            update.setString(2, canton);
                            update.setObject(3, lote.id);
                            update.setObject(4, tenant);
                            update.executeUpdate();
                          }
                        }));
      }
      emitirLoteActualizado(tenant, lote.id);
    }
    return snapshot(cargar(principal.tenantId(), batchId));
  }

  public LoteStatus ejecutarOcr(UUID batchId) {
    Lote lote = require(batchId);
    AuthPrincipal principal = AuthContext.require();
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    synchronized (lote) {
      lote.fase = "OCR";
    }
    int encolados = 0;
    for (Fila fila : lote.filas) {
      List<Archivo> pendientes;
      synchronized (fila) {
        if (!"PENDIENTE".equals(fila.ocrEstado)) {
          continue;
        }
        if (fila.expedienteId == null) {
          continue;
        }
        pendientes = new ArrayList<>();
        for (Archivo archivo : fila.archivos) {
          if (esFalloSubida(archivo)) {
            continue;
          }
          if (!archivo.ocrListo) {
            pendientes.add(archivo);
          }
        }
        if (pendientes.isEmpty()) {
          continue;
        }
        fila.ocrEstado = "PROCESANDO";
        fila.semaforo = "GRIS";
        fila.observaciones = null;
      }
      actualizarItemEnBd(lote.id, tenant, fila, false);
      for (Archivo archivo : pendientes) {
        encolarProcesarDocumento(lote, fila, archivo, principal);
        encolados++;
      }
    }
    actualizarContadoresLote(lote.id, tenant, lote.fase);
    LOG.info("ejecutar-ocr batch={} encolados={}", batchId, encolados);
    return cargar(principal.tenantId(), batchId).snapshot(encolados, 0);
  }

  /**
   * Reclasifica tipos documentales (IA + memoria del tenant) en cada expediente del lote. Sincroniza
   * {@code archivo.tipo} en el JSON del ítem para la grilla.
   */
  public ReclasificacionLoteResponse reclasificarTipos(UUID batchId) {
    Lote lote = require(batchId);
    AuthPrincipal principal = AuthContext.require();
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    int expedientes = 0;
    int documentosProcesados = 0;
    int documentosOmitidos = 0;
    int validacionesActualizadas = 0;
    List<ReclasificacionLoteFila> detalle = new ArrayList<>();
    for (Fila fila : lote.filas) {
      if (fila.expedienteId == null || fila.archivos.isEmpty()) {
        continue;
      }
      ReclasificacionExpedienteResponse resultado =
          clasificacionExpediente.reclasificarExpediente(fila.expedienteId.toString());
      expedientes++;
      documentosProcesados += resultado.procesados();
      documentosOmitidos += resultado.omitidos();
      if (resultado.validacionesRefrescadas()) {
        validacionesActualizadas++;
      }
      detalle.add(
          new ReclasificacionLoteFila(
              fila.clientRowId,
              fila.expedienteId,
              resultado.procesados(),
              resultado.omitidos()));
      Map<String, String> tipos =
          resultado.documentos().stream()
              .filter(item -> item.motivoOmision() == null)
              .filter(item -> StringUtils.hasText(item.tipoVigente()))
              .collect(
                  java.util.stream.Collectors.toMap(
                      ReclasificacionDocumentoItem::idDocumento,
                      ReclasificacionDocumentoItem::tipoVigente,
                      (a, b) -> b));
      if (!tipos.isEmpty()) {
        mutarFila(
            lote.id,
            tenant,
            fila.clientRowId,
            actual -> {
              for (Archivo archivo : actual.archivos) {
                String nuevo = tipos.get(archivo.fileId);
                if (StringUtils.hasText(nuevo)) {
                  archivo.tipo = nuevo;
                }
              }
              return true;
            });
      }
    }
    LOG.info(
        "reclasificar-tipos batch={} expedientes={} docsProcesados={} omitidos={}",
        batchId,
        expedientes,
        documentosProcesados,
        documentosOmitidos);
    return new ReclasificacionLoteResponse(
        batchId,
        expedientes,
        documentosProcesados,
        documentosOmitidos,
        validacionesActualizadas,
        detalle);
  }

  public LoteStatus reintentar(UUID batchId, String clientRowId) {
    Lote lote = require(batchId);
    AuthPrincipal principal = AuthContext.require();
    Fila fila = fila(lote, clientRowId);
    boolean soloIa;
    synchronized (fila) {
      soloIa =
          "ERROR".equals(fila.iaEstado)
              && "LISTO".equals(fila.ocrEstado)
              && !"ROJO".equals(fila.semaforo);
      if (soloIa) {
        fila.iaEstado = "EN_PROCESO";
        fila.iaResumen = null;
        if (fila.iaInicioMs == 0) {
          fila.iaInicioMs = System.currentTimeMillis();
        }
      } else if (fila.expedienteId == null
          || fila.archivos.stream().allMatch(IngestaMasivaEscrituracionService::esFalloSubida)) {
        throw ApiException.badRequest("La fila no tiene archivos guardados. No se llama a OCR.");
      } else {
        fila.archivos.removeIf(archivo -> esFalloSubida(archivo));
        boolean hayPendientes =
            fila.archivos.stream()
                .anyMatch(archivo -> !archivo.ocrListo || "ROJO".equals(archivo.semaforo));
        boolean forzarTodos = "ERROR".equals(fila.ocrEstado) && !hayPendientes;
        for (Archivo archivo : fila.archivos) {
          if (forzarTodos || !archivo.ocrListo || "ROJO".equals(archivo.semaforo)) {
            archivo.reset();
          }
        }
        fila.ocrEstado = "PROCESANDO";
        fila.semaforo = "GRIS";
        fila.iaEstado = "PENDIENTE";
        fila.iaResumen = null;
        fila.observaciones = null;
        fila.inicioMs = 0;
        fila.duracionMs = 0;
        fila.ocrDuracionMs = 0;
        fila.iaInicioMs = 0;
      }
    }
    synchronized (lote) {
      lote.fase = soloIa ? "IA" : "OCR";
    }
    for (Archivo archivo : fila.archivos) {
      if (esFalloSubida(archivo)) {
        continue;
      }
      if (soloIa || !archivo.ocrListo || "ROJO".equals(archivo.semaforo)) {
        encolarProcesarDocumento(lote, fila, archivo, principal);
      }
    }
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    actualizarItemEnBd(lote.id, tenant, fila, false);
    actualizarContadoresLote(lote.id, tenant, lote.fase);
    return snapshot(cargar(principal.tenantId(), batchId));
  }

  public LoteStatus reemplazar(
      UUID batchId, String clientRowId, MultipartFile file, String tipoDocumento, String fileId) {
    Lote lote = require(batchId);
    AuthPrincipal principal = AuthContext.require();
    Fila fila = fila(lote, clientRowId);
    if (fila.borradorId == null) {
      throw ApiException.badRequest("La fila no tiene borrador.");
    }
    if (file == null || file.isEmpty()) {
      throw ApiException.badRequest("Adjunta el archivo de reemplazo.");
    }
    String sesion = exigirExpediente(fila);
    String tipo = tipoDe(fila, tipoDocumento, file.getOriginalFilename());
    carga.borrarOcr(sesion, "consolidado");

    // Misma fila / físico: sobreescribir versión. No lee el binario viejo (puede faltar en disco).
    String targetId = StringUtils.hasText(fileId) ? fileId.trim() : null;
    if (!StringUtils.hasText(targetId)
        && IngestionMode.FISICO_ESCANEADO.name().equals(fila.ingestionMode)) {
      synchronized (fila) {
        for (Archivo archivo : fila.archivos) {
          if (!esFalloSubida(archivo) && StringUtils.hasText(archivo.fileId)) {
            targetId = archivo.fileId;
            break;
          }
        }
      }
    }

    final String docId;
    final String nombre;
    final byte[] contenido;
    if (StringUtils.hasText(targetId)) {
      carga.borrarOcr(sesion, targetId);
      StoredDoc replaced = carga.reemplazarArchivoOcr(sesion, targetId, file, tipo);
      docId = replaced.idDocumento();
      nombre = replaced.nombreOriginal();
      contenido = replaced.bytes();
    } else {
      DocumentoCargadoDTO doc = carga.subir(sesion, file);
      if (!IngestionMode.FISICO_ESCANEADO.name().equals(fila.ingestionMode)) {
        carga.asignarTipoHeuristico(sesion, doc.idDocumento(), tipo);
      }
      docId = doc.idDocumento();
      nombre = doc.nombreOriginal();
      contenido = carga.requireStoredDoc(sesion, docId).bytes();
    }
    Archivo nuevo = Archivo.nuevo(docId, nombre, tipo);
    medir(nuevo, contenido);

    synchronized (fila) {
      fila.archivos.removeIf(archivo -> esFalloSubida(archivo));
      if (StringUtils.hasText(targetId)) {
        String id = targetId;
        fila.archivos.removeIf(archivo -> id.equals(archivo.fileId));
      }
      fila.archivos.add(nuevo);
      fila.ocrEstado = "PROCESANDO";
      fila.semaforo = "GRIS";
      fila.iaEstado = "PENDIENTE";
      fila.iaResumen = null;
    }
    synchronized (lote) {
      lote.fase = "OCR";
    }
    Archivo ultimo = fila.archivos.get(fila.archivos.size() - 1);
    encolarProcesarDocumento(lote, fila, ultimo, principal);
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    actualizarItemEnBd(lote.id, tenant, fila, false);
    actualizarContadoresLote(lote.id, tenant, lote.fase);
    return snapshot(cargar(principal.tenantId(), batchId));
  }

  /**
   * Separa un PDF ya subido en partes (rangos de páginas + tipo). Crea un documento por parte,
   * archiva el original (no lo borra) y encola OCR para cada parte.
   */
  public LoteStatus separarArchivo(
      UUID batchId, String clientRowId, String fileId, List<SeparadorPdf.Parte> partes) {
    if (!StringUtils.hasText(fileId)) {
      throw ApiException.badRequest("fileId es obligatorio.");
    }
    Lote lote = require(batchId);
    AuthPrincipal principal = AuthContext.require();
    Fila fila = fila(lote, clientRowId);
    exigirGestionArchivos(fila);
    String sesion = exigirExpediente(fila);
    String origenId = fileId.trim();
    StoredDoc origen = carga.requireStoredDoc(sesion, origenId);
    List<byte[]> piezas = SeparadorPdf.separar(origen.bytes(), partes);
    List<Archivo> nuevos = new ArrayList<>();
    for (int i = 0; i < partes.size(); i++) {
      SeparadorPdf.Parte parte = partes.get(i);
      String nombre = nombreParte(origen.nombreOriginal(), i + 1, parte.desde(), parte.hasta());
      DocumentoCargadoDTO doc = carga.subirParte(sesion, nombre, piezas.get(i), parte.codigoTipo());
      Archivo parteArchivo = Archivo.nuevo(doc.idDocumento(), doc.nombreOriginal(), parte.codigoTipo().trim());
      medir(parteArchivo, piezas.get(i));
      nuevos.add(parteArchivo);
    }
    carga.archivar(sesion, origenId);
    carga.borrarOcr(sesion, origenId);
    synchronized (fila) {
      fila.archivos.removeIf(archivo -> origenId.equals(archivo.fileId));
      fila.archivos.addAll(nuevos);
      fila.ocrEstado = "PROCESANDO";
      fila.semaforo = "GRIS";
      fila.iaEstado = "PENDIENTE";
      fila.iaResumen = null;
    }
    synchronized (lote) {
      lote.fase = "OCR";
    }
    for (Archivo nuevo : nuevos) {
      encolarProcesarDocumento(lote, fila, nuevo, principal);
    }
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    actualizarItemEnBd(lote.id, tenant, fila, false);
    actualizarContadoresLote(lote.id, tenant, lote.fase);
    auditEvents.save(
        AuditEvent.of(
            principal.tenantId(),
            principal.userId(),
            "EXPEDIENTE_DOCUMENTO_SEPARADO",
            "EXPEDIENTE",
            fila.expedienteId,
            "OK",
            null,
            null));
    return snapshot(cargar(principal.tenantId(), batchId));
  }

  /** Páginas (solo PDF; null si no se puede leer) y tamaño real del archivo ya subido. */
  public ArchivoMetadatos metadatosArchivo(UUID batchId, String clientRowId, String fileId) {
    if (!StringUtils.hasText(fileId)) {
      throw ApiException.badRequest("fileId es obligatorio.");
    }
    Lote lote = require(batchId);
    AuthContext.require();
    Fila fila = fila(lote, clientRowId);
    if (fila.expedienteId == null) {
      throw ApiException.badRequest("La fila no tiene expediente.");
    }
    Archivo archivo = archivoDe(fila, fileId.trim());
    Integer paginas;
    long tamano;
    if (archivo != null && archivo.tamanoBytes != null) {
      // Medido al subir o separar: sin cargar el PDF en cada consulta.
      paginas = archivo.paginas;
      tamano = archivo.tamanoBytes;
    } else {
      // Lote anterior a la medición: se lee una vez por consulta y no se persiste (no cambia estado).
      StoredDoc doc = carga.requireStoredDoc(fila.expedienteId.toString(), fileId.trim());
      byte[] bytes = doc.bytes() == null ? new byte[0] : doc.bytes();
      paginas = paginasSeguras(bytes);
      tamano = bytes.length;
    }
    String cedula =
        carga.listarOcrResultados(fila.expedienteId.toString()).stream()
            .filter(r -> r != null && fileId.trim().equals(r.idDocumento()))
            .filter(
                r ->
                    r.tipoDocumento() != null
                        && ComparecientesService.TIPOS_CON_CEDULA.contains(r.tipoDocumento()))
            .map(r -> ComparecientesService.cedulaValida(r.textoOcr()))
            .filter(java.util.Objects::nonNull)
            .findFirst()
            .orElse(null);
    return new ArchivoMetadatos(fileId.trim(), paginas, tamano, cedula);
  }

  private static void medir(Archivo archivo, byte[] contenido) {
    byte[] bytes = contenido == null ? new byte[0] : contenido;
    archivo.tamanoBytes = (long) bytes.length;
    archivo.paginas = paginasSeguras(bytes);
  }

  /** null si el contenido no es un PDF legible: el archivo sigue siendo válido, solo sin páginas. */
  private static Integer paginasSeguras(byte[] contenido) {
    try {
      return SeparadorPdf.paginas(contenido);
    } catch (ApiException noEsPdf) {
      return null;
    }
  }

  /** cedula: primera cédula válida del OCR, solo en CEDULA y PAPELETA. */
  public record ArchivoMetadatos(String fileId, Integer paginas, long tamanoBytes, String cedula) {}

  private static String nombreParte(String original, int orden, int desde, int hasta) {
    String base = original == null || original.isBlank() ? "documento" : original;
    int punto = base.lastIndexOf('.');
    String raiz = punto > 0 ? base.substring(0, punto) : base;
    return raiz + " - parte " + orden + " (p" + desde + "-" + hasta + ").pdf";
  }

  public LoteStatus eliminarArchivo(UUID batchId, String clientRowId, String fileId) {
    if (!StringUtils.hasText(fileId)) {
      throw ApiException.badRequest("fileId es obligatorio.");
    }
    Lote lote = require(batchId);
    AuthPrincipal principal = AuthContext.require();
    Fila fila = fila(lote, clientRowId);
    exigirGestionArchivos(fila);
    String docId = fileId.trim();
    Archivo existente = archivoDe(fila, docId);
    if (existente == null) {
      throw ApiException.notFound("Archivo no encontrado en la fila.");
    }
    String sesion = exigirExpediente(fila);
    if (!esFalloSubida(existente)) {
      carga.borrarOcr(sesion, docId);
      carga.eliminar(sesion, docId);
    }
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    mutarFila(
        lote.id,
        tenant,
        clientRowId,
        actual -> {
          exigirGestionArchivos(actual);
          if (!actual.archivos.removeIf(archivo -> docId.equals(archivo.fileId))) {
            return false;
          }
          actualizarEstadoFilaTrasQuitarArchivos(actual);
          return true;
        });
    synchronized (lote) {
      lote.fase = "ARCHIVOS";
    }
    actualizarContadoresLote(lote.id, tenant, "ARCHIVOS");
    emitirLoteActualizado(tenant, lote.id);
    return snapshot(cargar(principal.tenantId(), batchId));
  }

  public LoteStatus vaciarArchivos(UUID batchId, String clientRowId) {
    Lote lote = require(batchId);
    AuthPrincipal principal = AuthContext.require();
    Fila fila = fila(lote, clientRowId);
    exigirGestionArchivos(fila);
    String sesion = exigirExpediente(fila);
    List<String> docIds = new ArrayList<>();
    synchronized (fila) {
      for (Archivo archivo : fila.archivos) {
        if (StringUtils.hasText(archivo.fileId)) {
          docIds.add(archivo.fileId);
        }
      }
    }
    for (String docId : docIds) {
      Archivo archivo = archivoDe(fila, docId);
      if (archivo == null || esFalloSubida(archivo)) {
        continue;
      }
      try {
        carga.borrarOcr(sesion, docId);
        carga.eliminar(sesion, docId);
      } catch (RuntimeException ex) {
        LOG.warn("vaciar-archivos docId={} expediente={}: {}", docId, sesion, ex.getMessage());
      }
    }
    carga.borrarOcr(sesion, "consolidado");
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    mutarFila(
        lote.id,
        tenant,
        clientRowId,
        actual -> {
          exigirGestionArchivos(actual);
          actual.archivos.clear();
          actualizarEstadoFilaTrasQuitarArchivos(actual);
          return true;
        });
    synchronized (lote) {
      lote.fase = "ARCHIVOS";
    }
    actualizarContadoresLote(lote.id, tenant, "ARCHIVOS");
    emitirLoteActualizado(tenant, lote.id);
    return snapshot(cargar(principal.tenantId(), batchId));
  }

  private static void exigirGestionArchivos(Fila fila) {
    synchronized (fila) {
      if ("PROCESANDO".equals(fila.ocrEstado)) {
        throw ApiException.conflict(
            "Hay OCR en curso en esta fila. Espere a que termine antes de quitar archivos.");
      }
      if ("CONSOLIDANDO".equals(fila.iaEstado) || "EN_PROCESO".equals(fila.iaEstado)) {
        throw ApiException.conflict("Hay cotejo IA en curso en esta fila.");
      }
    }
  }

  private static void actualizarEstadoFilaTrasQuitarArchivos(Fila fila) {
    fila.archivos.removeIf(IngestaMasivaEscrituracionService::esFalloSubida);
    fila.ocrEstado = "PENDIENTE";
    fila.semaforo = "GRIS";
    fila.iaEstado = "PENDIENTE";
    fila.iaResumen = null;
    fila.observaciones = null;
    fila.confianza = 0;
    for (Archivo archivo : fila.archivos) {
      archivo.semaforo = "GRIS";
      archivo.ocrListo = false;
      archivo.confianza = 0;
      archivo.legible = false;
    }
  }

  /** Catálogo de tipos para clasificar antes de crear el lote (sin expediente). */
  public List<TipoPermitidoDTO> tiposDeProducto(String productCode, String canton) {
    return carga.tiposDeProducto(productCode, canton);
  }

  public LotesPageDto listarLotes(
      int page, int size, String status, String producto, String canton, String q) {
    AuthPrincipal principal = AuthContext.require();
    int pagina = Math.max(page, 0);
    int tamano = Math.min(Math.max(size, 1), 100);
    String statusFiltro = textoFiltro(status);
    String productoFiltro = textoFiltro(producto);
    String cantonFiltro = textoFiltro(canton);
    String busqueda = textoFiltro(q);
    List<LoteListItemDto> items = new ArrayList<>();
    for (Object row :
        consultaLotes(
                false,
                principal.tenantId(),
                productoFiltro,
                cantonFiltro,
                busqueda,
                statusFiltro,
                tamano,
                pagina * tamano)
            .getResultList()) {
      items.add(mapLoteListItem((Object[]) row));
    }
    Number total =
        (Number)
            consultaLotes(
                    true,
                    principal.tenantId(),
                    productoFiltro,
                    cantonFiltro,
                    busqueda,
                    statusFiltro,
                    tamano,
                    0)
                .getSingleResult();
    return new LotesPageDto(items, total.longValue(), pagina, tamano);
  }

  public LoteListItemDto detalleLote(UUID batchId) {
    AuthPrincipal principal = AuthContext.require();
    List<?> rows =
        entityManager
            .createNativeQuery(sqlLoteDetalle())
            .setParameter("tenant", principal.tenantId())
            .setParameter("batchId", batchId)
            .getResultList();
    if (rows.isEmpty()) {
      throw ApiException.notFound("Lote de ingesta no encontrado.");
    }
    return mapLoteListItem((Object[]) rows.get(0));
  }

  public List<ExpedienteEnLoteDto> listarExpedientesLote(UUID batchId) {
    Lote lote = require(batchId);
    Map<String, List<Fila>> porExpediente =
        lote.filas.stream()
            .filter(f -> f.expedienteId != null)
            .collect(Collectors.groupingBy(f -> f.expedienteId.toString()));

    return porExpediente.entrySet().stream()
        .map(
            e -> {
              List<Fila> filas = e.getValue();
              Fila first = filas.get(0);

              String sem =
                  filas.stream()
                      .flatMap(f -> f.archivos.stream())
                      .map(a -> a.semaforo)
                      .reduce("GRIS", IngestaMasivaEscrituracionService::peor);

              String obs =
                  filas.stream()
                      .flatMap(f -> f.archivos.stream())
                      .filter(a -> a.ocrListo && !a.legible)
                      .findFirst()
                      .map(a -> "Documento ilegible: " + a.nombre)
                      .orElse(
                          filas.stream()
                              .filter(f -> "ERROR".equals(f.ocrEstado))
                              .findFirst()
                              .map(f -> f.observaciones)
                              .orElse(null));

              int totalArch = filas.stream().mapToInt(f -> f.archivos.size()).sum();
              int legibles =
                  (int)
                      filas.stream()
                          .flatMap(f -> f.archivos.stream())
                          .filter(a -> a.legible)
                          .count();

              String codigo =
                  StringUtils.hasText(first.codigo)
                      ? first.codigo
                      : shortUuid(first.expedienteId);

              return new ExpedienteEnLoteDto(
                  e.getKey(),
                  first.clientRowId,
                  codigo,
                  first.cliente,
                  first.clienteIdentificacion,
                  first.productCode,
                  first.canton,
                  totalArch,
                  legibles,
                  sem,
                  obs,
                  first.ocrEstado,
                  first.iaEstado,
                  ultimaActualizacion(filas),
                  progresoDe(first.ocrEstado, first.iaEstado));
            })
        .sorted(
            Comparator.comparing(
                ExpedienteEnLoteDto::ultimaActualizacion,
                Comparator.nullsLast(Comparator.reverseOrder())))
        .toList();
  }

  public LoteStatus procesarIa(UUID batchId) {
    Lote lote = require(batchId);
    AuthPrincipal principal = AuthContext.require();
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    JobsEnCola colaViva = jobs.enColaDelLote(tenant, batchId);
    if (colaViva.iaEncolados() > 0) {
      throw ApiException.conflict(
          "Ya hay cotejo IA en curso o en cola para este lote. Espere a que termine.");
    }
    synchronized (lote) {
      lote.fase = "IA";
    }
    int encolados = 0;
    List<?> rows =
        entityManager
            .createNativeQuery(
                """
                SELECT i.client_row_id, i.expediente_id, CAST(i.detalle AS text)
                FROM app.ingesta_item i
                WHERE i.lote_id = :lote AND i.tenant_id = :tenant
                """)
            .setParameter("lote", batchId)
            .setParameter("tenant", tenant)
            .getResultList();
    for (Object row : rows) {
      Object[] cols = (Object[]) row;
      String itemId = String.valueOf(cols[0]);
      UUID expedienteId = uuidONull(cols[1]);
      Fila fila = leerFila(String.valueOf(cols[2]));
      String motivo = motivoSkipIa(fila, expedienteId);
      if (motivo != null) {
        LOG.info("skip item={} motivo={}", itemId, motivo);
        continue;
      }
      fila.clientRowId = itemId;
      fila.expedienteId = expedienteId;
      if (!encolarProcesarIa(lote, fila, principal.tenantId(), principal.userId())) {
        LOG.info("skip item={} motivo=jobIaYaEnCola", itemId);
        continue;
      }
      LOG.info("encolar PROCESAR_IA_EXPEDIENTE item={} expediente={}", itemId, expedienteId);
      encolados++;
    }
    LOG.info("procesarIa batch={} encolados={}", batchId, encolados);
    if (encolados > 0) {
      actualizarContadoresLote(lote.id, tenant, "IA");
      emitirLoteActualizado(tenant, lote.id);
    }
    return snapshot(cargar(principal.tenantId(), batchId));
  }

  /** Estado del lote con los jobs vivos en app.jobs (incluye el job que está emitiendo). */
  private LoteStatus snapshot(Lote lote) {
    JobsEnCola enCola = jobs.enColaDelLote(lote.tenantId, lote.id);
    return lote.snapshot(enCola.encolados(), enCola.iaEncolados());
  }

  public LoteStatus overrideExpediente(UUID batchId, UUID expedienteId, String motivo) {
    if (motivo == null || motivo.trim().length() < MOTIVO_VALIDACION_MIN) {
      throw ApiException.badRequest(
          "El motivo debe tener al menos " + MOTIVO_VALIDACION_MIN + " caracteres.");
    }
    AuthPrincipal principal = AuthContext.require();
    Lote lote = require(batchId);
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    String justificacion = motivo.trim();
    int[] actualizadas = new int[1];
    tx.executeWithoutResult(
        status ->
            entityManager
                .unwrap(Session.class)
                .doWork(
                    connection -> {
                      aplicarTenant(connection, tenant);
                      List<String[]> antes = new ArrayList<>();
                      try (PreparedStatement select =
                          connection.prepareStatement(
                              """
                              SELECT client_row_id,
                                     COALESCE(detalle->>'semaforo', 'GRIS'),
                                     detalle->>'observaciones'
                              FROM app.ingesta_item
                              WHERE lote_id = ? AND expediente_id = ? AND tenant_id = ?
                              """)) {
                        select.setObject(1, batchId);
                        select.setObject(2, expedienteId);
                        select.setObject(3, tenant);
                        try (ResultSet rs = select.executeQuery()) {
                          while (rs.next()) {
                            antes.add(new String[] {rs.getString(1), rs.getString(2), rs.getString(3)});
                          }
                        }
                      }
                      exigirValidable(antes.stream().map(r -> r[1]).toList());
                      try (PreparedStatement update =
                          connection.prepareStatement(
                              """
                              UPDATE app.ingesta_item
                              SET estado = 'COMPLETADO',
                                  detalle = jsonb_set(
                                      jsonb_set(
                                          jsonb_set(detalle, '{ocrEstado}', '"COMPLETADO"'),
                                          '{iaEstado}', '"PENDIENTE"'
                                      ),
                                      '{semaforo}', '"VERDE"'
                                  )
                              WHERE lote_id = ? AND expediente_id = ? AND tenant_id = ?
                              """)) {
                        update.setObject(1, batchId);
                        update.setObject(2, expedienteId);
                        update.setObject(3, tenant);
                        actualizadas[0] = update.executeUpdate();
                      }
                      try (PreparedStatement insert =
                          connection.prepareStatement(
                              """
                              INSERT INTO app.ingesta_override
                                (id, tenant_id, lote_id, expediente_id, item_id, justificacion,
                                 aprobado_por, semaforo_antes, observacion_antes)
                              VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                              """)) {
                        for (String[] row : antes) {
                          UUID itemId;
                          try {
                            itemId = UUID.fromString(row[0]);
                          } catch (IllegalArgumentException ex) {
                            LOG.warn("override sin auditoría item={} no es UUID", row[0]);
                            continue;
                          }
                          String semaforo = row[1] == null ? "GRIS" : row[1];
                          if (semaforo.length() > 16) {
                            semaforo = semaforo.substring(0, 16);
                          }
                          insert.setObject(1, UUID.randomUUID());
                          insert.setObject(2, tenant);
                          insert.setObject(3, batchId);
                          insert.setObject(4, expedienteId);
                          insert.setObject(5, itemId);
                          insert.setString(6, justificacion);
                          insert.setObject(7, principal.userId());
                          insert.setString(8, semaforo);
                          insert.setString(9, row[2]);
                          insert.addBatch();
                        }
                        insert.executeBatch();
                      }
                    }));
    if (actualizadas[0] == 0) {
      throw ApiException.notFound("Expediente no encontrado en el lote.");
    }
    auditEvents.save(
        AuditEvent.of(
            tenant, principal.userId(), "EXPEDIENTE_VALIDADO", "EXPEDIENTE", expedienteId, "OK", null, null));
    emitirLoteActualizado(tenant, batchId);
    Lote fresh = cargar(tenant, batchId);
    if (fresh == null) {
      throw ApiException.notFound("Lote de ingesta no encontrado.");
    }
    return snapshot(fresh);
  }

  public LoteStatus confirmarLote(UUID batchId, String confirmadoPor) {
    AuthPrincipal principal = AuthContext.require();
    Lote lote = require(batchId);
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    UUID usuario = usuarioConfirmacion(confirmadoPor, principal.userId(), batchId);
    tx.executeWithoutResult(
        status ->
            entityManager
                .unwrap(Session.class)
                .doWork(
                    connection -> {
                      aplicarTenant(connection, tenant);
                      int filas = contarItems(connection, batchId, tenant);
                      if (filas == 0) {
                        throw ApiException.badRequest("El lote no tiene filas.");
                      }
                      if (contarRojos(connection, batchId, tenant) > 0) {
                        throw new ApiException(
                            HttpStatus.CONFLICT,
                            "COA_LOTE_CON_ROJOS",
                            "No se puede confirmar un lote con archivos en rojo");
                      }
                      try (PreparedStatement update =
                          connection.prepareStatement(
                              """
                              UPDATE app.ingesta_lote
                              SET status_revision = 'CONFIRMADO', confirmado_por = ?, confirmado_at = NOW()
                              WHERE id = ? AND tenant_id = ?
                              """)) {
                        update.setObject(1, usuario);
                        update.setObject(2, batchId);
                        update.setObject(3, tenant);
                        if (update.executeUpdate() == 0) {
                          throw ApiException.notFound("Lote de ingesta no encontrado.");
                        }
                      }
                    }));
    Lote fresh = cargar(tenant, batchId);
    if (fresh == null) {
      throw ApiException.notFound("Lote de ingesta no encontrado.");
    }
    return snapshot(fresh);
  }

  /** Acción inversa de confirmar: el lote vuelve a «Por revisar» (BORRADOR). Idempotente. */
  public LoteStatus marcarPorRevisar(UUID batchId) {
    AuthPrincipal principal = AuthContext.require();
    Lote lote = require(batchId);
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    int[] cambios = new int[1];
    tx.executeWithoutResult(
        status ->
            entityManager
                .unwrap(Session.class)
                .doWork(
                    connection -> {
                      aplicarTenant(connection, tenant);
                      try (PreparedStatement update =
                          connection.prepareStatement(
                              """
                              UPDATE app.ingesta_lote
                              SET status_revision = 'BORRADOR', confirmado_por = NULL, confirmado_at = NULL
                              WHERE id = ? AND tenant_id = ? AND status_revision = 'CONFIRMADO' AND deleted_at IS NULL
                              """)) {
                        update.setObject(1, batchId);
                        update.setObject(2, tenant);
                        cambios[0] = update.executeUpdate();
                      }
                    }));
    if (cambios[0] > 0) {
      auditEvents.save(
          AuditEvent.of(tenant, principal.userId(), "LOTE_POR_REVISAR", "LOTE", batchId, "OK", null, null));
    }
    return snapshot(cargarOCorte(tenant, batchId));
  }

  /** Lote nuevo en BORRADOR con las mismas filas (producto, cantón, modo), sin NIP, archivos ni OCR. */
  public LoteStatus duplicarLote(UUID batchId) {
    AuthPrincipal principal = AuthContext.require();
    Lote origen = require(batchId);
    List<FilaRequest> filas = new ArrayList<>();
    for (Fila fila : origen.filas) {
      filas.add(
          new FilaRequest(
              fila.clientRowId, null, fila.productCode, fila.canton, fila.ingestionMode));
    }
    LoteStatus nuevo = crear(new CrearLoteRequest(filas));
    auditEvents.save(
        AuditEvent.of(
            principal.tenantId(),
            principal.userId(),
            "LOTE_DUPLICADO",
            "LOTE",
            nuevo.batchId(),
            "OK",
            null,
            null));
    return nuevo;
  }

  /**
   * Borrado lógico. Bloquea: lote CONFIRMADO, OCR/IA en cola o en curso, y expedientes ya fuera de
   * DRAFT (promovidos). No toca los borradores ni los expedientes del lote.
   */
  public void eliminarLote(UUID batchId) {
    AuthPrincipal principal = AuthContext.require();
    Lote lote = require(batchId);
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    int[] enCurso = new int[1];
    int[] promovidos = new int[1];
    String[] estado = new String[1];
    tx.executeWithoutResult(
        status ->
            entityManager
                .unwrap(Session.class)
                .doWork(
                    connection -> {
                      aplicarTenant(connection, tenant);
                      try (PreparedStatement select =
                          connection.prepareStatement(
                              """
                              SELECT l.status_revision,
                                (SELECT count(*) FROM app.ingesta_item i
                                  WHERE i.lote_id = l.id AND i.tenant_id = l.tenant_id
                                    AND i.estado IN ('PENDIENTE','EN_PROCESO')),
                                (SELECT count(*) FROM app.ingesta_item i
                                   JOIN app.legal_case c ON c.id = i.expediente_id AND c.tenant_id = i.tenant_id
                                  WHERE i.lote_id = l.id AND i.tenant_id = l.tenant_id
                                    AND c.status <> 'DRAFT')
                              FROM app.ingesta_lote l
                              WHERE l.id = ? AND l.tenant_id = ? AND l.deleted_at IS NULL
                              """)) {
                        select.setObject(1, batchId);
                        select.setObject(2, tenant);
                        try (ResultSet rs = select.executeQuery()) {
                          if (!rs.next()) {
                            throw ApiException.notFound("Lote de ingesta no encontrado.");
                          }
                          estado[0] = rs.getString(1);
                          enCurso[0] = rs.getInt(2);
                          promovidos[0] = rs.getInt(3);
                        }
                      }
                    }));
    exigirEliminable(
        estado[0], enCurso[0], jobs.enColaDelLote(tenant, batchId).encolados(), promovidos[0]);
    tx.executeWithoutResult(
        status ->
            entityManager
                .unwrap(Session.class)
                .doWork(
                    connection -> {
                      aplicarTenant(connection, tenant);
                      try (PreparedStatement update =
                          connection.prepareStatement(
                              """
                              UPDATE app.ingesta_lote
                              SET deleted_at = NOW(), deleted_by = ?
                              WHERE id = ? AND tenant_id = ? AND deleted_at IS NULL
                              """)) {
                        update.setObject(1, principal.userId());
                        update.setObject(2, batchId);
                        update.setObject(3, tenant);
                        if (update.executeUpdate() == 0) {
                          throw ApiException.notFound("Lote de ingesta no encontrado.");
                        }
                      }
                    }));
    auditEvents.save(
        AuditEvent.of(tenant, principal.userId(), "LOTE_ELIMINADO", "LOTE", batchId, "OK", null, null));
  }

  /** Regla de borrado lógico de un lote. Un lote promovido es el que tiene expedientes fuera de DRAFT. */
  static void exigirEliminable(String estado, int enCurso, int encolados, int promovidos) {
    if ("CONFIRMADO".equals(estado)) {
      throw new ApiException(
          HttpStatus.CONFLICT, "LOTE_CONFIRMADO", "No se puede eliminar un lote confirmado.");
    }
    if (enCurso > 0 || encolados > 0) {
      throw new ApiException(
          HttpStatus.CONFLICT,
          "LOTE_EN_PROCESO",
          "El lote tiene procesos en curso. Espere a que terminen antes de eliminarlo.");
    }
    if (promovidos > 0) {
      throw new ApiException(
          HttpStatus.CONFLICT,
          "LOTE_CON_EXPEDIENTES_PROMOVIDOS",
          "No se puede eliminar un lote con expedientes ya promovidos.");
    }
  }

  /** Validar (pasar a verde) solo aplica a un expediente en rojo o en ámbar. */
  static void exigirValidable(List<String> semaforosActuales) {
    if (!semaforosActuales.isEmpty()
        && semaforosActuales.stream().noneMatch(s -> "ROJO".equals(s) || "NARANJA".equals(s))) {
      throw new ApiException(
          HttpStatus.CONFLICT,
          "EXPEDIENTE_NO_VALIDABLE",
          "Solo se valida un expediente en rojo o en ámbar.");
    }
  }

  /** Excel con una fila por expediente. Sin confianza ni semáforo nuevos: lo que el lote ya tiene. */
  public byte[] exportarResumen(UUID batchId) {
    AuthPrincipal principal = AuthContext.require();
    Lote lote = require(batchId);
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    List<List<Object>> filas = new ArrayList<>();
    for (Fila fila : lote.filas) {
      long total = fila.archivos.size();
      long ok = fila.archivos.stream().filter(a -> !esFalloSubida(a) && a.legible).count();
      List<String> hallazgos = new ArrayList<>();
      if (StringUtils.hasText(fila.observaciones)) {
        hallazgos.add(fila.observaciones);
      }
      if (!fila.faltantes.isEmpty()) {
        hallazgos.add("Faltan: " + String.join(", ", fila.faltantes));
      }
      filas.add(
          List.of(
              fila.codigo == null ? "" : fila.codigo,
              fila.cliente == null ? "" : fila.cliente,
              fila.productCode == null ? "" : fila.productCode,
              fila.canton == null ? "" : fila.canton,
              ok,
              total,
              fila.confianza,
              fila.semaforo == null ? "" : fila.semaforo,
              String.join(" · ", hallazgos)));
    }
    auditEvents.save(
        AuditEvent.of(tenant, principal.userId(), "LOTE_EXPORTADO", "LOTE", batchId, "OK", null, null));
    return ResumenLoteXlsx.escribir(
        List.of(
            "Código",
            "Titular",
            "Producto",
            "Cantón",
            "PDF ok",
            "PDF total",
            "Confianza",
            "Semáforo",
            "Hallazgos"),
        filas);
  }

  /**
   * Reclasifica un archivo de la fila. El tipo lo valida el catálogo del producto (carga); después
   * se re-ligan los comparecientes por cédula y se recalcula la completitud de la fila.
   */
  public LoteStatus reclasificarArchivo(
      UUID batchId, String clientRowId, String fileId, ActualizarTipoRequest body) {
    if (!StringUtils.hasText(fileId)) {
      throw ApiException.badRequest("fileId es obligatorio.");
    }
    AuthPrincipal principal = AuthContext.require();
    Lote lote = require(batchId);
    UUID tenant = lote.tenantId != null ? lote.tenantId : principal.tenantId();
    Fila fila = fila(lote, clientRowId);
    exigirGestionArchivos(fila);
    if (IngestionMode.FISICO_ESCANEADO.name().equals(fila.ingestionMode)) {
      throw ApiException.badRequest("En modo físico escaneado el tipo del documento es fijo.");
    }
    String docId = fileId.trim();
    if (archivoDe(fila, docId) == null) {
      throw ApiException.notFound("Archivo no encontrado en la fila.");
    }
    String sesion = exigirExpediente(fila);
    String codigo = body.codigoTipoDocumento().trim();
    carga.actualizarTipo(sesion, docId, new ActualizarTipoRequest(codigo, body.descripcion()));
    mutarFila(
        lote.id,
        tenant,
        clientRowId,
        actual -> {
          Archivo archivo = archivoDe(actual, docId);
          if (archivo == null) {
            return false;
          }
          archivo.tipo = codigo;
          actual.faltantes = documentosFaltantes(tenant, actual);
          return true;
        });
    comparecientes.religarDocumento(sesion, docId, codigo);
    auditEvents.save(
        AuditEvent.of(
            tenant,
            principal.userId(),
            "DOCUMENTO_RECLASIFICADO",
            "EXPEDIENTE",
            fila.expedienteId,
            "OK",
            null,
            null));
    emitirLoteActualizado(tenant, lote.id);
    return snapshot(cargarOCorte(tenant, batchId));
  }

  private Lote cargarOCorte(UUID tenant, UUID batchId) {
    Lote fresh = cargar(tenant, batchId);
    if (fresh == null) {
      throw ApiException.notFound("Lote de ingesta no encontrado.");
    }
    return fresh;
  }

  /**
   * Quien confirma es siempre el usuario de la sesión. {@code confirmadoPor} del body se ignora:
   * antes permitía registrar la confirmación a nombre de otro usuario.
   */
  static UUID usuarioConfirmacion(String confirmadoPor, UUID actual, UUID loteId) {
    if (confirmadoPor != null
        && !confirmadoPor.isBlank()
        && !confirmadoPor.trim().equalsIgnoreCase(String.valueOf(actual))) {
      LOG.warn(
          "confirmar lote={}: confirmadoPor del cliente ({}) distinto del usuario de la sesión; se usa la sesión",
          loteId,
          confirmadoPor);
    }
    return actual;
  }

  private static int contarItems(Connection connection, UUID loteId, UUID tenant) throws java.sql.SQLException {
    try (PreparedStatement query =
        connection.prepareStatement(
            "SELECT COUNT(*) FROM app.ingesta_item WHERE lote_id = ? AND tenant_id = ?")) {
      query.setObject(1, loteId);
      query.setObject(2, tenant);
      try (ResultSet rs = query.executeQuery()) {
        return rs.next() ? rs.getInt(1) : 0;
      }
    }
  }

  private static int contarRojos(Connection connection, UUID loteId, UUID tenant) throws java.sql.SQLException {
    try (PreparedStatement query =
        connection.prepareStatement(
            """
            SELECT COUNT(*) FROM app.ingesta_item
            WHERE lote_id = ? AND tenant_id = ?
              AND (detalle->>'semaforo' = 'ROJO' OR detalle->>'ocrEstado' = 'ERROR')
            """)) {
      query.setObject(1, loteId);
      query.setObject(2, tenant);
      try (ResultSet rs = query.executeQuery()) {
        return rs.next() ? rs.getInt(1) : 0;
      }
    }
  }

  /** Unicidad del NIP por tenant (mismo criterio que el índice de app.legal_case). */
  private boolean nipOcupado(UUID tenantId, String codigo) {
    Number n =
        (Number)
            entityManager
                .createNativeQuery("SELECT count(*) FROM app.legal_case WHERE tenant_id = ? AND code = ? AND deleted_at IS NULL")
                .setParameter(1, tenantId)
                .setParameter(2, codigo)
                .getSingleResult();
    return n.longValue() > 0;
  }

  private Fila crearFila(AuthPrincipal principal, FilaRequest request) {
    String mode = IngestionMode.from(request.ingestionMode()).name();
    String codigo = StringUtils.hasText(request.codigo()) ? request.codigo().trim() : request.productCode();
    Fila fila = new Fila(request.clientRowId().trim(), codigo, request.productCode().trim(), request.canton().trim(), mode);
    if (StringUtils.hasText(request.codigo()) && nipOcupado(principal.tenantId(), codigo)) {
      fila.ocrEstado = "ERROR";
      fila.semaforo = "ROJO";
      fila.observaciones = "El NIP " + codigo + " ya existe como expediente. Usa otro NIP.";
      return fila;
    }
    try {
      var creado =
          carga.crearBorrador(new CrearBorradorRequest(null, fila.productCode, fila.canton, fila.ingestionMode));
      UUID borradorId = UUID.fromString(creado.id());
      boolean borradorEnBd = borradores.find(borradorId, principal.tenantId()).isPresent();
      LOG.info(
          "ingesta-masiva batch fila={} borradorCreado={} existeEnBd={}",
          fila.clientRowId,
          borradorId,
          borradorEnBd);
      if (!borradorEnBd) {
        throw ApiException.badRequest("El borrador " + borradorId + " no quedó persistido.");
      }
      fila.borradorId = borradorId;
      CaseDetailItem caso =
          promocion.promover(
              new PromoverBorradorRequest(
                  borradorId, codigo, codigo, null, null, null, null, null, null));
      fila.expedienteId = caso.id();
      fila.codigo = StringUtils.hasText(caso.code()) ? caso.code() : codigo;
      fila.ocrEstado = "PENDIENTE";
      LOG.info(
          "ingesta-masiva batch fila={} borradorCreado={} expedienteCreado={}",
          fila.clientRowId,
          fila.borradorId,
          fila.expedienteId);
    } catch (RuntimeException ex) {
      fila.ocrEstado = "ERROR";
      fila.semaforo = "ROJO";
      fila.observaciones = mensaje(ex);
      LOG.warn("ingesta-masiva fila {} no creada: {}", fila.clientRowId, fila.observaciones);
    }
    return fila;
  }

  public SseEmitter stream(UUID batchId) {
    require(batchId);
    return ssePublisher.abrir(batchId, 30L * 60L * 1000L);
  }

  public int lotesConOyentes() {
    return ssePublisher.expedientesConOyentes();
  }

  public ResumenLote resumen(UUID batchId) {
    Lote lote = require(batchId);
    Object[] c =
        (Object[])
            entityManager
                .createNativeQuery(
                    """
                    SELECT count(*)::int,
                           count(*) FILTER (WHERE estado = 'COMPLETADO')::int,
                           count(*) FILTER (WHERE estado = 'ERROR')::int,
                           count(*) FILTER (WHERE estado IN ('PENDIENTE', 'EN_PROCESO'))::int
                      FROM app.ingesta_item
                     WHERE lote_id = :lote AND tenant_id = :tenant
                    """)
                .setParameter("lote", batchId)
                .setParameter("tenant", lote.tenantId)
                .getSingleResult();
    int total = ((Number) c[0]).intValue();
    int completados = ((Number) c[1]).intValue();
    int fallidos = ((Number) c[2]).intValue();
    int enProceso = ((Number) c[3]).intValue();
    return new ResumenLote(batchId, total, completados, enProceso, fallidos, 0, snapshot(lote));
  }

  /** Reintento manual de una fila: borra el consolidado y reencola sus archivos. */
  public LoteStatus reintentarItem(UUID batchId, String itemId) {
    Fila fila = fila(require(batchId), itemId);
    if (fila.expedienteId != null) {
      carga.borrarOcr(fila.expedienteId.toString(), "consolidado");
    }
    return reintentar(batchId, itemId);
  }

  private void encolarProcesarDocumento(Lote lote, Fila fila, Archivo archivo, AuthPrincipal principal) {
    synchronized (fila) {
      if (fila.inicioMs == 0) {
        fila.inicioMs = System.currentTimeMillis();
      }
    }
    ProcesarDocumento payload =
        new ProcesarDocumento(
            lote.id,
            fila.clientRowId,
            fila.expedienteId,
            archivo.fileId,
            "expedientes/" + fila.expedienteId + "/" + archivo.fileId,
            principal.tenantId(),
            principal.userId(),
            archivo.tipo);
    try {
      jobs.encolar(principal.tenantId(), "PROCESAR_DOCUMENTO", objectMapper.writeValueAsString(payload), workerId);
    } catch (JsonProcessingException ex) {
      throw ApiException.badRequest("No se pudo encolar el documento.");
    } catch (Exception e) {
      LOG.error("Fallo al insertar en app.jobs: ", e);
      throw ApiException.badRequest(
          "No se pudo encolar el procesamiento del documento. " + e.getMessage());
    }
    LOG.info("job PROCESAR_DOCUMENTO lote={} item={} doc={}", payload.loteId(), payload.itemId(), payload.docId());
  }

  /**
   * Encadena (paso 11): al cerrar el OCR del último documento de la fila, encola su IA sin esperar a
   * process-ia. Si falla, el OCR ya quedó bien: se registra en WARN y el usuario puede lanzar IA a mano.
   */
  private void encolarIaAlCerrarOcr(UUID loteId, UUID tenantId, UUID userId, String itemId) {
    try {
      Lote lote = cargar(tenantId, loteId, itemId);
      if (lote == null || lote.filas.isEmpty()) {
        return;
      }
      Fila fila = lote.filas.get(0);
      if (motivoSkipIa(fila, fila.expedienteId) != null) {
        return;
      }
      if (encolarProcesarIa(lote, fila, tenantId, userId)) {
        actualizarContadoresLote(loteId, tenantId, "IA");
        emitirLoteActualizado(tenantId, loteId);
      }
    } catch (RuntimeException ex) {
      // El OCR ya está cerrado: solo se avisa en el item para reintentar, sin marcarlo como fallido.
      LOG.error("encadenar IA lote={} item={} no encolada; el OCR queda completado", loteId, itemId, ex);
      try {
        if (mutarFila(
            loteId,
            tenantId,
            itemId,
            actual -> {
              marcarIaNoEncolada(actual);
              return true;
            })) {
          emitirLoteActualizado(tenantId, loteId);
        }
      } catch (RuntimeException avisoEx) {
        LOG.error("no se pudo avisar IA no encolada lote={} item={}", loteId, itemId, avisoEx);
      }
    }
  }

  static final String MSG_IA_NO_ENCOLADA = "IA no encolada: reintentar";

  /** Solo el mensaje visible: el estado del OCR y de la IA no cambian. */
  static void marcarIaNoEncolada(Fila fila) {
    fila.iaMensajeUsuario = MSG_IA_NO_ENCOLADA;
  }

  /** Lectura de pruebas: estado del OCR y mensaje visible de la IA. */
  static String estadoOcrDe(Fila fila) {
    return fila.ocrEstado;
  }

  static String mensajeIaDe(Fila fila) {
    return fila.iaMensajeUsuario;
  }

  private boolean encolarProcesarIa(Lote lote, Fila fila, UUID tenantId, UUID userId) {
    ProcesarIaExpediente payload =
        new ProcesarIaExpediente(
            lote.id,
            fila.clientRowId,
            fila.expedienteId,
            tenantId,
            userId,
            fila.expedienteId.toString());
    String idempotencyKey = "ingesta-ia:" + lote.id + ":" + fila.clientRowId;
    try {
      boolean nuevo =
          jobs.encolarIaExpediente(
              tenantId, objectMapper.writeValueAsString(payload), workerId, idempotencyKey);
      if (nuevo) {
        LOG.info("job PROCESAR_IA_EXPEDIENTE lote={} item={}", payload.loteId(), payload.itemId());
      }
      return nuevo;
    } catch (JsonProcessingException ex) {
      throw ApiException.badRequest("No se pudo encolar el cotejo IA.");
    }
  }

  public void procesarDocumento(ProcesarDocumento payload, BooleanSupplier cancelado) {
    Lote lote = cargar(payload.tenantId(), payload.loteId(), payload.itemId());
    Fila fila = lote == null ? null : filaONull(lote, payload.itemId());
    Archivo archivo = fila == null ? null : archivoDe(fila, payload.docId());
    UUID tenantId = payload.tenantId();
    UUID loteId = payload.loteId();
    try {
      if (payload.expedienteId() == null) {
        throw ApiException.badRequest("Sin expediente. No se llama a OCR.");
      }
      String sesion = payload.expedienteId().toString();
      StoredDoc guardado = carga.requireStoredDoc(sesion, payload.docId());
      if (guardado.bytes() == null || guardado.bytes().length == 0) {
        throw ApiException.badRequest("El archivo no está guardado. No se llama a OCR.");
      }
      LayoutExtractResult layout = ocr.evaluarYExtraer(guardado.bytes(), guardado.mimeType());
      if (cancelado.getAsBoolean()) {
        LOG.warn("job PROCESAR_DOCUMENTO cancelado por timeout item={}", payload.itemId());
        return;
      }
      String texto = layout.texto() == null ? "" : layout.texto();
      boolean legible =
          layout.calidad() != null && layout.calidad().legible() && StringUtils.hasText(texto);
      if (!legible) {
        abortarErrorTecnicoArchivo(
            lote, fila, tenantId, loteId, payload.itemId(), payload.docId(), MSG_ILEGIBLE);
        return;
      }
      String tipo = archivo == null ? payload.tipoDocumento() : archivo.tipo;
      int confianza =
          layout.calidad() == null ? 0 : porcentaje(layout.calidad().promedioConfianza());
      carga.guardarResultadoOcr(
          sesion,
          new DocumentoOcrResultadoDTO(
              payload.docId(), guardado.nombreOriginal(), tipo, texto, null, "LEGIBLE", null, confianza));
      ClasificacionDocumentoService.Resultado clasificacion =
          clasificador.clasificar(sesion, payload.docId(), texto, Modo.ASIGNAR);
      if (StringUtils.hasText(clasificacion.tipoVigente())) {
        tipo = clasificacion.tipoVigente();
      } else if (StringUtils.hasText(clasificacion.tipoAsignado())) {
        tipo = clasificacion.tipoAsignado();
      }
      if (clasificacion.ejecutado()
          && clasificacion.tipoAsignado() != null
          && !clasificacion.tipoAsignado().equalsIgnoreCase(payload.tipoDocumento())) {
        LOG.info(
            "ingesta-masiva clasificación doc={} heurística={} ia={} confianza={}",
            payload.docId(),
            payload.tipoDocumento(),
            clasificacion.tipoAsignado(),
            clasificacion.confianza());
      }
      final String tipoFinal = tipo;
      carga.guardarResultadoOcr(
          sesion,
          new DocumentoOcrResultadoDTO(
              payload.docId(),
              guardado.nombreOriginal(),
              tipoFinal,
              texto,
              null,
              "LEGIBLE",
              null,
              confianza));
      boolean[] bloqueada = new boolean[1];
      boolean[] cerroOcr = new boolean[1];
      if (fila != null && lote != null) {
        // Misma resolución de requisitos que wizard y EJD.V1 (producto + cantón + condiciones).
        List<String> faltantes = documentosFaltantes(tenantId, fila);
        boolean escrita =
            mutarFila(
                loteId,
                tenantId,
                payload.itemId(),
                actual -> {
                  if ("CONSOLIDANDO".equals(actual.iaEstado) || "COMPLETADO".equals(actual.iaEstado)) {
                    return false;
                  }
                  Archivo procesado = archivoDe(actual, payload.docId());
                  if (procesado != null) {
                    procesado.tipo = tipoFinal;
                    procesado.texto = texto;
                    procesado.legible = true;
                    procesado.ocrListo = true;
                    procesado.semaforo = semaforoDe(false, true, confianza);
                    procesado.confianza = confianza;
                  }
                  bloqueada[0] = filaExpedienteBloqueado(actual);
                  if (bloqueada[0]) {
                    marcarExpedienteBloqueado(actual);
                  } else if (esUltimoArchivo(actual)) {
                    actual.cerrarOcr(faltantes);
                    cerroOcr[0] = true;
                  }
                  return true;
                });
        if (!escrita) {
          LOG.warn("resultado OCR descartado: IA ya tomó el item {}", payload.itemId());
          return;
        }
        actualizarContadoresLote(loteId, tenantId, lote.fase);
        if (encadenarIa && cerroOcr[0] && !bloqueada[0]) {
          encolarIaAlCerrarOcr(loteId, tenantId, payload.userId(), payload.itemId());
        }
      }
      if (bloqueada[0]) {
        emitirItemError(loteId, payload.itemId(), MSG_EXPEDIENTE_BLOQUEADO);
        return;
      }
      if (lote != null) {
        emitirLoteActualizado(tenantId, loteId);
      }
    } catch (Exception ex) {
      if (cancelado.getAsBoolean()) {
        LOG.warn("job PROCESAR_DOCUMENTO cancelado por timeout item={}", payload.itemId());
        return;
      }
      String detalle = ex.getMessage() == null || ex.getMessage().isBlank() ? ex.getClass().getSimpleName() : ex.getMessage();
      LOG.error("job PROCESAR_DOCUMENTO ERROR lote={} item={} doc={} error_log={}", payload.loteId(), payload.itemId(), payload.docId(), detalle);
      if (lote == null) {
        lote = cargar(tenantId, loteId, payload.itemId());
      }
      if (fila == null && lote != null) {
        fila = filaONull(lote, payload.itemId());
      }
      abortarErrorTecnicoArchivo(
          lote, fila, tenantId, loteId, payload.itemId(), payload.docId(), detalle);
    }
  }

  private static final String MSG_ILEGIBLE = "El documento no contiene texto legible.";
  private static final String MSG_EXPEDIENTE_BLOQUEADO =
      "Expediente bloqueado. Corrija los archivos con error.";

  private static String mensajeErrorTecnicoArchivo(String detalle) {
    return "Error técnico en archivo: " + detalle;
  }

  private static boolean esFalloSubida(Archivo archivo) {
    return archivo != null
        && StringUtils.hasText(archivo.fileId)
        && archivo.fileId.startsWith("upload-error-");
  }

  private static boolean filaExpedienteBloqueado(Fila fila) {
    if (fila == null) {
      return false;
    }
    synchronized (fila) {
      if ("ERROR".equals(fila.ocrEstado) || "ERROR".equals(fila.iaEstado)) {
        return true;
      }
      for (Archivo item : fila.archivos) {
        if (esFalloSubida(item)) {
          return true;
        }
        if ("ROJO".equals(item.semaforo) || (item.ocrListo && !item.legible)) {
          return true;
        }
      }
    }
    return false;
  }

  private static void marcarExpedienteBloqueado(Fila fila) {
    fila.ocrEstado = "ERROR";
    fila.semaforo = "ROJO";
    fila.iaEstado = "ERROR";
    fila.observaciones = MSG_EXPEDIENTE_BLOQUEADO;
    fila.iaResumen = MSG_EXPEDIENTE_BLOQUEADO;
  }

  private void abortarErrorTecnicoArchivo(
      Lote lote,
      Fila fila,
      UUID tenantId,
      UUID loteId,
      String itemId,
      String docId,
      String detalle) {
    if (fila == null || lote == null) {
      return;
    }
    String observaciones = mensajeErrorTecnicoArchivo(detalle);
    mutarFila(
        loteId,
        tenantId,
        itemId,
        actual -> {
          Archivo archivo = archivoDe(actual, docId);
          if (archivo != null) {
            archivo.fallo(detalle);
          }
          actual.ocrEstado = "ERROR";
          actual.semaforo = "ROJO";
          actual.iaEstado = "ERROR";
          actual.observaciones = observaciones;
          actual.iaResumen = observaciones;
          return true;
        });
    actualizarContadoresLote(loteId, tenantId, lote.fase);
    emitirItemError(loteId, itemId, observaciones);
  }

  /** Fallo terminal de un job: requiere el contexto de auth y tenant del payload. */
  public void marcarItemComoError(UUID loteId, String itemId, String motivo) {
    Lote lote = cargar(AuthContext.require().tenantId(), loteId, itemId);
    if (lote == null) {
      throw ApiException.notFound("Lote de ingesta no encontrado.");
    }
    fila(lote, itemId);
    mutarFila(
        loteId,
        lote.tenantId,
        itemId,
        actual -> {
          actual.ocrEstado = "ERROR";
          actual.semaforo = "ROJO";
          actual.iaEstado = "ERROR";
          actual.observaciones = motivo;
          return true;
        });
    actualizarContadoresLote(loteId, lote.tenantId, lote.fase);
    emitirItemError(loteId, itemId, motivo);
  }

  /** Lee y escribe {@code detalle} bajo FOR UPDATE: los jobs paralelos de una fila no se pisan. */
  private boolean mutarFila(UUID loteId, UUID tenant, String itemId, Predicate<Fila> cambio) {
    Boolean escrita =
        tx.execute(
            status -> {
              Fila fila = leerFilaBloqueada(loteId, tenant, itemId);
              if (!cambio.test(fila)) {
                return false;
              }
              actualizarItemEnBd(loteId, tenant, fila, false);
              return true;
            });
    return Boolean.TRUE.equals(escrita);
  }

  private Fila leerFilaBloqueada(UUID loteId, UUID tenant, String itemId) {
    String detalle =
        entityManager
            .unwrap(Session.class)
            .doReturningWork(
                connection -> {
                  aplicarTenant(connection, tenant);
                  try (PreparedStatement select =
                      connection.prepareStatement(
                          """
                          SELECT CAST(detalle AS text) FROM app.ingesta_item
                          WHERE client_row_id = ? AND lote_id = ? AND tenant_id = ?
                          FOR UPDATE
                          """)) {
                    select.setString(1, itemId);
                    select.setObject(2, loteId);
                    select.setObject(3, tenant);
                    try (ResultSet rs = select.executeQuery()) {
                      if (!rs.next()) {
                        throw new IllegalStateException("Item no existe en BD: " + itemId);
                      }
                      return rs.getString(1);
                    }
                  }
                });
    return leerFila(detalle);
  }

  private void persistirItemWorker(Lote lote, Fila fila) {
    UUID tenant = lote.tenantId != null ? lote.tenantId : TenantContext.getTenantId();
    actualizarItemEnBd(lote.id, tenant, fila, false);
    actualizarContadoresLote(lote.id, tenant, lote.fase);
  }

  /**
   * Un solo worker por fila puede pasar de PENDIENTE a CONSOLIDANDO (disparo de IA).
   *
   * @return true si este worker tomó el lock
   */
  private boolean intentarTomarControlIa(UUID loteId, UUID tenant, String clientRowId) {
    int[] filas = new int[1];
    tx.executeWithoutResult(
        status ->
            entityManager
                .unwrap(Session.class)
                .doWork(
                    connection -> {
                      aplicarTenant(connection, tenant);
                      try (PreparedStatement update =
                          connection.prepareStatement(
                              """
                              UPDATE app.ingesta_item
                              SET detalle = jsonb_set(detalle, '{iaEstado}', '"CONSOLIDANDO"', true),
                                  estado = 'EN_PROCESO'
                              WHERE client_row_id = ? AND lote_id = ? AND tenant_id = ?
                                AND COALESCE(detalle->>'iaEstado', 'PENDIENTE') = 'PENDIENTE'
                              """)) {
                        update.setString(1, clientRowId);
                        update.setObject(2, loteId);
                        update.setObject(3, tenant);
                        filas[0] = update.executeUpdate();
                      }
                    }));
    return filas[0] == 1;
  }

  public void procesarIaExpediente(ProcesarIaExpediente payload, BooleanSupplier cancelado) {
    try {
      Lote lote = cargar(payload.tenantId(), payload.loteId(), payload.itemId());
      Fila fila = lote == null ? null : filaONull(lote, payload.itemId());
      if (fila == null || lote == null || fila.expedienteId == null) {
        throw new IllegalStateException("Fila no encontrada: " + payload.itemId());
      }
      if (filaExpedienteBloqueado(fila)) {
        throw new IllegalStateException("Expediente bloqueado");
      }
      String sesion =
          StringUtils.hasText(payload.sessionId())
              ? payload.sessionId()
              : payload.expedienteId().toString();
      synchronized (fila) {
        fila.iaEstado = "EN_PROCESO";
        fila.iaResumen = null;
        fila.iaMensajeUsuario = null;
        fila.iaErrorCodigo = null;
        if (fila.iaInicioMs == 0) {
          fila.iaInicioMs = System.currentTimeMillis();
        }
      }
      persistirItemWorker(lote, fila);
      String unido = textoConsolidado(sesion);
      if (!StringUtils.hasText(unido)) {
        throw new IllegalStateException("Sin texto OCR consolidable.");
      }
      carga.guardarResultadoOcr(
          sesion,
          new DocumentoOcrResultadoDTO(
              "consolidado", "consolidado", "CONSOLIDADO", unido, null, "LEGIBLE", null, fila.confianza));
      ProcesarExpedienteCompletoResult resultado =
          ia.analizarExpedienteConPromptProducto(
              payload.expedienteId(), new AnalysisRequestDTO(Boolean.TRUE, sesion));
      if (cancelado.getAsBoolean()) {
        LOG.warn("job PROCESAR_IA_EXPEDIENTE cancelado por timeout item={}", payload.itemId());
        return;
      }
      String resumen = "OK";
      if (resultado.dictamen() != null && StringUtils.hasText(resultado.dictamen().estado())) {
        resumen = resultado.dictamen().estado();
      }
      synchronized (fila) {
        fila.iaEstado = "COMPLETADO";
        fila.iaResumen = resumen;
        fila.ocrEstado = "COMPLETADO";
        if (fila.inicioMs > 0) {
          fila.duracionMs = Math.max(0, System.currentTimeMillis() - fila.inicioMs);
        } else {
          long ocr = Math.max(0L, fila.ocrDuracionMs);
          long ia =
              fila.iaInicioMs > 0 ? Math.max(0, System.currentTimeMillis() - fila.iaInicioMs) : 0L;
          fila.duracionMs = ocr + ia;
        }
      }
      persistirItemWorker(lote, fila);
      emitirLoteActualizado(payload.tenantId(), payload.loteId(), true);
      loteNotificaciones.revisarCierreLote(payload.tenantId(), payload.loteId(), payload.userId());
    } catch (RuntimeException ex) {
      if (cancelado.getAsBoolean()) {
        LOG.warn("job PROCESAR_IA_EXPEDIENTE cancelado por timeout item={}", payload.itemId());
        return;
      }
      String motivo =
          ex.getMessage() == null || ex.getMessage().isBlank()
              ? ex.getClass().getSimpleName()
              : ex.getMessage();
      LOG.error("job PROCESAR_IA_EXPEDIENTE ERROR lote={} item={} error_log={}", payload.loteId(), payload.itemId(), motivo);
      ProveedorIaErrores.Clasificacion cls =
          proveedorIaAlertas.registrarFallo(
              payload.tenantId(),
              payload.userId(),
              "Ingesta masiva · cotejo IA",
              motivo,
              "/administracion?seccion=ia");
      try {
        persistirErrorIa(payload, motivo, cls);
      } catch (RuntimeException persistEx) {
        LOG.error("no se pudo persistir error IA item={}", payload.itemId(), persistEx);
      }
      emitirItemError(payload.loteId(), payload.itemId(), cls.mensajeUsuario());
      loteNotificaciones.revisarCierreLote(payload.tenantId(), payload.loteId(), payload.userId());
    }
  }

  private void emitirLoteActualizado(UUID tenantId, UUID loteId) {
    emitirLoteActualizado(tenantId, loteId, false);
  }

  private void emitirLoteActualizado(UUID tenantId, UUID loteId, boolean iaCompletada) {
    Lote fresh = cargar(tenantId, loteId);
    if (fresh == null) {
      return;
    }
    LoteStatus status = snapshot(fresh);
    ssePublisher.publicarPayloadPlano(loteId, "DOCUMENTO_LISTO", status);
    if (iaCompletada) {
      ssePublisher.publicarPayloadPlano(loteId, "IA_COMPLETADA", status);
    }
  }

  private static boolean esUltimoArchivo(Fila fila) {
    for (Archivo archivo : fila.archivos) {
      if (!esFalloSubida(archivo) && !archivo.ocrListo) {
        return false;
      }
    }
    return true;
  }

  private String textoConsolidado(String sesion) {
    StringBuilder sb = new StringBuilder();
    for (DocumentoTextoOcr row : textoOcr.findByIdExpedienteOrderByCreatedAtAsc(sesion)) {
      if ("consolidado".equals(row.getIdDocumento()) || !StringUtils.hasText(row.getTextoOcr())) {
        continue;
      }
      String tipo = StringUtils.hasText(row.getTipoDocumento()) ? row.getTipoDocumento() : row.getIdDocumento();
      sb.append("=== DOCUMENTO: ").append(tipo).append(" ===\n");
      sb.append(row.getTextoOcr().trim()).append("\n\n");
    }
    return sb.toString().trim();
  }

  private Fila filaONull(Lote lote, String clientRowId) {
    for (Fila fila : lote.filas) {
      if (fila.clientRowId.equals(clientRowId)) {
        return fila;
      }
    }
    return null;
  }

  private Archivo archivoDe(Fila fila, String docId) {
    for (Archivo archivo : fila.archivos) {
      if (archivo.fileId.equals(docId)) {
        return archivo;
      }
    }
    return null;
  }

  private void emitirItemError(UUID loteId, String itemId, String mensaje) {
    ssePublisher.publicarPayloadPlano(
        loteId, "ITEM_ERROR", java.util.Map.of("itemId", itemId, "mensaje", mensaje));
  }

  private String exigirBorrador(Fila fila, String recibido) {
    UUID esperado = fila.borradorId;
    LOG.info(
        "ingesta-masiva upload fila={} borradorRecibido={} borradorCreado={} expedienteCreado={}",
        fila.clientRowId,
        recibido,
        esperado,
        fila.expedienteId);
    if (esperado == null) {
      throw ApiException.badRequest("La fila no tiene borrador. Vuelve a crear el lote.");
    }
    if (!StringUtils.hasText(recibido) || !esperado.toString().equalsIgnoreCase(recibido.trim())) {
      throw ApiException.badRequest(
          "El id enviado (" + recibido + ") no es el borrador de la fila (" + esperado + ").");
    }
    boolean existe = borradores.find(esperado, AuthContext.require().tenantId()).isPresent();
    LOG.info("ingesta-masiva upload borrador={} existeEnBd={}", esperado, existe);
    if (!existe) {
      throw ApiException.badRequest("El borrador " + esperado + " no existe. No se procesa OCR.");
    }
    return esperado.toString();
  }

  private String exigirExpediente(Fila fila) {
    UUID expedienteId = fila.expedienteId;
    LOG.info(
        "ingesta-masiva upload fila={} expedienteCreado={} borradorCreado={}",
        fila.clientRowId,
        expedienteId,
        fila.borradorId);
    if (expedienteId == null) {
      throw ApiException.badRequest("La fila no tiene expediente. Vuelve a crear el lote.");
    }
    String id = expedienteId.toString();
    boolean existe = casos.context(id) != null;
    LOG.info("ingesta-masiva upload expediente={} existeEnBd={}", expedienteId, existe);
    if (!existe) {
      throw ApiException.badRequest("El expediente " + expedienteId + " no existe. No se procesa OCR.");
    }
    return id;
  }

  /**
   * Obligatorios de la resolución única que no tienen archivo de su tipo. Aviso en la fila
   * (NARANJA), nunca bloquea. Si la resolución falla se registra y la fila sigue sin aviso.
   */
  private List<String> documentosFaltantes(UUID tenantId, Fila fila) {
    if (IngestionMode.FISICO_ESCANEADO.name().equals(fila.ingestionMode) || fila.archivos.isEmpty()) {
      return List.of();
    }
    try {
      Set<String> presentes = new LinkedHashSet<>();
      for (Archivo archivo : fila.archivos) {
        if (StringUtils.hasText(archivo.tipo)) {
          presentes.add(archivo.tipo);
        }
      }
      List<String> faltan = new ArrayList<>();
      var resolucion =
          productos.resolverRequisitos(tenantId, fila.expedienteId, fila.productCode, fila.canton);
      for (var requisito : resolucion.requisitos()) {
        if (requisito.obligatorio()
            && StringUtils.hasText(requisito.tipo())
            && !presentes.contains(requisito.tipo())) {
          String nombre =
              StringUtils.hasText(requisito.descripcion()) ? requisito.descripcion() : requisito.tipo();
          if (!faltan.contains(nombre)) {
            faltan.add(nombre);
          }
        }
      }
      return faltan;
    } catch (RuntimeException ex) {
      LOG.warn(
          "ingesta-masiva faltantes no calculados fila={}: {}",
          fila.clientRowId,
          ex.getClass().getSimpleName());
      return List.of();
    }
  }

  private static String sqlLotes(
      boolean contar, boolean producto, boolean canton, boolean q, boolean qId, boolean status) {
    String cuerpo =
        """
        SELECT
          l.id,
          l.created_at,
          l.producto,
          l.canton,
          l.status_revision,
          l.estado,
          l.total_filas,
          COUNT(i.client_row_id) AS total_exp,
          COUNT(i.client_row_id) FILTER (WHERE i.estado = 'COMPLETADO' AND i.detalle->>'semaforo' = 'VERDE') AS verdes,
          COUNT(i.client_row_id) FILTER (WHERE i.estado = 'COMPLETADO' AND i.detalle->>'semaforo' = 'NARANJA') AS naranjas,
          COUNT(i.client_row_id) FILTER (WHERE i.estado = 'ERROR' OR i.detalle->>'semaforo' = 'ROJO') AS rojos,
          COUNT(i.client_row_id) FILTER (WHERE i.estado = 'COMPLETADO') AS completados,
          COUNT(i.client_row_id) FILTER (WHERE i.estado IN ('PENDIENTE','EN_PROCESO')) AS en_proceso
        FROM app.ingesta_lote l
        LEFT JOIN app.ingesta_item i ON i.lote_id = l.id AND i.tenant_id = l.tenant_id
        WHERE l.tenant_id = :tenant AND l.deleted_at IS NULL
        """
            + (producto ? " AND l.producto = :producto" : "")
            + (canton ? " AND l.canton = :canton" : "")
            // UUID completo: igualdad por PK. Fragmento: búsqueda parcial (sin índice).
            + (qId ? " AND l.id = :qId" : q ? " AND l.id::text ILIKE '%' || :q || '%'" : "")
            + """
         GROUP BY l.id, l.created_at, l.producto, l.canton, l.status_revision, l.estado, l.total_filas
        """
            + (status
                ? """
                 HAVING CASE
                   WHEN l.status_revision = 'CONFIRMADO' THEN 'CONFIRMADO'
                   WHEN COUNT(i.client_row_id) FILTER (WHERE i.estado IN ('PENDIENTE','EN_PROCESO')) > 0 THEN 'PROCESANDO'
                   WHEN COUNT(i.client_row_id) > 0 THEN 'REVISAR'
                   ELSE 'BORRADOR'
                 END = :status
                """
                : "");
    if (contar) {
      return "SELECT count(*) FROM (" + cuerpo + ") lotes";
    }
    return cuerpo + " ORDER BY l.created_at DESC LIMIT :limite OFFSET :offset";
  }

  private static String sqlLoteDetalle() {
    return """
        SELECT
          l.id,
          l.created_at,
          l.producto,
          l.canton,
          l.status_revision,
          l.estado,
          l.total_filas,
          COUNT(i.client_row_id) AS total_exp,
          COUNT(i.client_row_id) FILTER (WHERE i.estado = 'COMPLETADO' AND i.detalle->>'semaforo' = 'VERDE') AS verdes,
          COUNT(i.client_row_id) FILTER (WHERE i.estado = 'COMPLETADO' AND i.detalle->>'semaforo' = 'NARANJA') AS naranjas,
          COUNT(i.client_row_id) FILTER (WHERE i.estado = 'ERROR' OR i.detalle->>'semaforo' = 'ROJO') AS rojos,
          COUNT(i.client_row_id) FILTER (WHERE i.estado = 'COMPLETADO') AS completados,
          COUNT(i.client_row_id) FILTER (WHERE i.estado IN ('PENDIENTE','EN_PROCESO')) AS en_proceso
        FROM app.ingesta_lote l
        LEFT JOIN app.ingesta_item i ON i.lote_id = l.id AND i.tenant_id = l.tenant_id
        WHERE l.tenant_id = :tenant AND l.id = :batchId AND l.deleted_at IS NULL
        GROUP BY l.id, l.created_at, l.producto, l.canton, l.status_revision, l.estado, l.total_filas
        """;
  }

  private jakarta.persistence.Query consultaLotes(
      boolean contar,
      UUID tenant,
      String producto,
      String canton,
      String q,
      String status,
      int limite,
      int offset) {
    UUID qId = uuidONull(q);
    var consulta =
        entityManager.createNativeQuery(
            sqlLotes(
                contar,
                producto != null,
                canton != null,
                q != null && qId == null,
                qId != null,
                status != null));
    consulta.setParameter("tenant", tenant);
    if (producto != null) {
      consulta.setParameter("producto", producto);
    }
    if (canton != null) {
      consulta.setParameter("canton", canton);
    }
    if (qId != null) {
      consulta.setParameter("qId", qId);
    } else if (q != null) {
      consulta.setParameter("q", q);
    }
    if (status != null) {
      consulta.setParameter("status", status);
    }
    if (!contar) {
      consulta.setParameter("limite", limite);
      consulta.setParameter("offset", offset);
    }
    return consulta;
  }

  private static UUID uuidONull(String valor) {
    if (valor == null || valor.trim().length() != 36) {
      return null;
    }
    try {
      return UUID.fromString(valor.trim());
    } catch (IllegalArgumentException ex) {
      return null;
    }
  }

  private static LoteListItemDto mapLoteListItem(Object[] row) {
    int totalFilas = numero(row[6]);
    int totalItems = numero(row[7]);
    int enProceso = numero(row[12]);
    return new LoteListItemDto(
        (UUID) row[0],
        aFecha(row[1]),
        row[2] == null ? null : String.valueOf(row[2]),
        row[3] == null ? null : String.valueOf(row[3]),
        totalFilas,
        numero(row[8]),
        numero(row[9]),
        numero(row[10]),
        statusCalculado(String.valueOf(row[4]), enProceso, totalItems, numero(row[10])),
        row[5] == null ? null : String.valueOf(row[5]),
        numero(row[11]),
        enProceso);
  }

  private static String statusCalculado(String persistido, int enProceso, int totalItems, int rojos) {
    if ("CONFIRMADO".equals(persistido)) {
      return "CONFIRMADO";
    }
    if (totalItems == 0) {
      return "BORRADOR";
    }
    if (rojos > 0 || enProceso > 0) {
      return "POR_REVISAR";
    }
    return "REVISAR";
  }

  private static String valorComun(List<String> valores) {
    Set<String> distintos = new LinkedHashSet<>();
    for (String valor : valores) {
      if (StringUtils.hasText(valor)) {
        distintos.add(valor.trim());
      }
    }
    if (distintos.isEmpty()) {
      return null;
    }
    if (distintos.size() == 1) {
      return distintos.iterator().next();
    }
    return "MIXTO";
  }

  private static String textoFiltro(String valor) {
    return StringUtils.hasText(valor) ? valor.trim() : null;
  }

  private static int numero(Object valor) {
    return valor == null ? 0 : ((Number) valor).intValue();
  }

  private static UUID uuidONull(Object valor) {
    if (valor instanceof UUID id) {
      return id;
    }
    return valor == null ? null : UUID.fromString(valor.toString());
  }

  private static String motivoSkipIa(Fila fila, UUID expedienteId) {
    if (expedienteId == null || fila == null) {
      return "ocrIncompleto";
    }
    if ("EN_PROCESO".equals(fila.iaEstado) || "CONSOLIDANDO".equals(fila.iaEstado)) {
      return "iaEnCurso";
    }
    if ("COMPLETADO".equals(fila.iaEstado) || "OK".equals(fila.iaEstado)) {
      return "iaHecha";
    }
    if (StringUtils.hasText(fila.iaResumen)
        && !"ERROR".equals(fila.iaEstado)
        && !"PENDIENTE".equals(fila.iaEstado)) {
      return "iaHecha";
    }
    for (Archivo archivo : fila.archivos) {
      if ("ROJO".equals(archivo.semaforo)) {
        return "semaforoRojo";
      }
    }
    if (!"LISTO".equals(fila.ocrEstado) && !"COMPLETADO".equals(fila.ocrEstado)) {
      return "ocrIncompleto";
    }
    return null;
  }

  private void persistirErrorIa(
      ProcesarIaExpediente payload, String motivo, ProveedorIaErrores.Clasificacion clasificacion) {
    Lote lote = cargar(payload.tenantId(), payload.loteId(), payload.itemId());
    Fila fila = lote == null ? null : filaONull(lote, payload.itemId());
    if (lote == null || fila == null) {
      return;
    }
    synchronized (fila) {
      fila.iaEstado = "ERROR";
      fila.iaResumen = recortar(motivo, 400);
      fila.iaErrorCodigo = clasificacion.codigo();
      fila.iaMensajeUsuario = clasificacion.mensajeUsuario();
    }
    persistirItemWorker(lote, fila);
  }

  private static OffsetDateTime aFecha(Object valor) {
    if (valor == null) {
      return null;
    }
    if (valor instanceof OffsetDateTime fecha) {
      return fecha;
    }
    if (valor instanceof Instant instante) {
      return instante.atOffset(ZoneOffset.UTC);
    }
    if (valor instanceof Timestamp marca) {
      return marca.toInstant().atOffset(ZoneOffset.UTC);
    }
    if (valor instanceof LocalDateTime local) {
      return local.atOffset(ZoneOffset.UTC);
    }
    return OffsetDateTime.parse(valor.toString());
  }

  private Lote require(UUID batchId) {
    AuthPrincipal principal = AuthContext.require();
    Lote lote = cargar(principal.tenantId(), batchId);
    if (lote == null) {
      throw ApiException.notFound("Lote de ingesta no encontrado.");
    }
    return lote;
  }


  private void persistir(Lote lote) {
    try {
      persistirEnBd(lote);
    } catch (Exception e) {
      LOG.error("Error persistiendo lote: {}", e.getMessage(), e);
      throw e;
    }
  }

  /** Misma conexión de la transacción JPA: SET LOCAL y luego los INSERT. */
  private void persistirEnBd(Lote lote) {
    UUID tenant = lote.tenantId != null ? lote.tenantId : TenantContext.getTenantId();
    int hechas = 0;
    for (Fila fila : lote.filas) {
      if ("COMPLETADO".equals(estadoItem(fila))) {
        hechas++;
      }
    }
    int completadas = hechas;
    tx.executeWithoutResult(
        status ->
            entityManager.unwrap(Session.class).doWork(connection -> escribirLote(connection, lote, tenant, completadas)));
  }

  private void escribirLote(Connection connection, Lote lote, UUID tenant, int hechas) throws java.sql.SQLException {
    aplicarTenant(connection, tenant);
    try (PreparedStatement upsert =
        connection.prepareStatement(
            """
            INSERT INTO app.ingesta_lote
              (id, tenant_id, estado, total_filas, filas_completadas, producto, canton)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT (id) DO UPDATE SET
              estado = EXCLUDED.estado,
              total_filas = EXCLUDED.total_filas,
              filas_completadas = EXCLUDED.filas_completadas,
              producto = COALESCE(EXCLUDED.producto, app.ingesta_lote.producto),
              canton = COALESCE(EXCLUDED.canton, app.ingesta_lote.canton)
            """)) {
      upsert.setObject(1, lote.id);
      upsert.setObject(2, tenant);
      upsert.setString(3, lote.fase);
      upsert.setInt(4, lote.filas.size());
      upsert.setInt(5, hechas);
      upsert.setString(6, lote.producto);
      upsert.setString(7, lote.canton);
      upsert.executeUpdate();
    }
    int orden = 0;
    try (PreparedStatement upsertItem =
        connection.prepareStatement(
            """
            INSERT INTO app.ingesta_item
              (id, tenant_id, lote_id, client_row_id, orden, expediente_id, borrador_id,
               estado, porcentaje_progreso, error_log, detalle)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?::jsonb)
            ON CONFLICT (lote_id, client_row_id) DO UPDATE SET
              orden = EXCLUDED.orden,
              expediente_id = EXCLUDED.expediente_id,
              borrador_id = EXCLUDED.borrador_id,
              estado = EXCLUDED.estado,
              porcentaje_progreso = EXCLUDED.porcentaje_progreso,
              error_log = EXCLUDED.error_log,
              detalle = EXCLUDED.detalle
            """)) {
      for (Fila fila : lote.filas) {
        String estado = estadoItem(fila);
        upsertItem.setObject(1, UUID.randomUUID());
        upsertItem.setObject(2, tenant);
        upsertItem.setObject(3, lote.id);
        upsertItem.setString(4, fila.clientRowId);
        upsertItem.setInt(5, orden++);
        upsertItem.setObject(6, fila.expedienteId);
        upsertItem.setObject(7, fila.borradorId);
        upsertItem.setString(8, estado);
        upsertItem.setInt(9, "COMPLETADO".equals(estado) ? 100 : 0);
        upsertItem.setString(10, "ERROR".equals(estado) ? fila.observaciones : null);
        upsertItem.setString(11, json(fila));
        upsertItem.executeUpdate();
      }
    }
  }

  /**
   * Actualiza una sola fila del lote.
   *
   * @param soloSiIaLibre si true, no sobrescribe filas en CONSOLIDANDO/COMPLETADO (OCR concurrente)
   * @return filas actualizadas (&gt; 0)
   */
  private boolean actualizarItemEnBd(UUID loteId, UUID tenant, Fila fila, boolean soloSiIaLibre) {
    int[] filas = new int[1];
    int[] existe = new int[1];
    tx.executeWithoutResult(
        status ->
            entityManager
                .unwrap(Session.class)
                .doWork(
                    connection -> {
                      aplicarTenant(connection, tenant);
                      String estado = estadoItem(fila);
                      String sql =
                          """
                          UPDATE app.ingesta_item
                          SET estado = ?, porcentaje_progreso = ?, error_log = ?, detalle = ?::jsonb
                          WHERE client_row_id = ? AND lote_id = ? AND tenant_id = ?
                          """
                              + (soloSiIaLibre
                                  ? " AND COALESCE(detalle->>'iaEstado', 'PENDIENTE') NOT IN ('CONSOLIDANDO', 'COMPLETADO')"
                                  : "");
                      try (PreparedStatement update = connection.prepareStatement(sql)) {
                        update.setString(1, estado);
                        update.setInt(2, "COMPLETADO".equals(estado) ? 100 : 0);
                        update.setString(3, "ERROR".equals(estado) ? fila.observaciones : null);
                        update.setString(4, json(fila));
                        update.setString(5, fila.clientRowId);
                        update.setObject(6, loteId);
                        update.setObject(7, tenant);
                        filas[0] = update.executeUpdate();
                        if (filas[0] == 0) {
                          try (PreparedStatement count =
                              connection.prepareStatement(
                                  """
                                  SELECT COUNT(*) FROM app.ingesta_item
                                  WHERE client_row_id = ? AND lote_id = ? AND tenant_id = ?
                                  """)) {
                            count.setString(1, fila.clientRowId);
                            count.setObject(2, loteId);
                            count.setObject(3, tenant);
                            try (ResultSet rs = count.executeQuery()) {
                              existe[0] = rs.next() ? rs.getInt(1) : 0;
                            }
                          }
                        }
                      }
                    }));
    if (filas[0] == 0) {
      if (existe[0] > 0 && !soloSiIaLibre) {
        LOG.error(
            "actualizarItemEnBd FAIL itemId={} loteId={} tenant={} — fila existe pero UPDATE afectó 0 filas. RLS o WHERE mal.",
            fila.clientRowId,
            loteId,
            tenant);
        throw new IllegalStateException("Persistencia item falló: " + fila.clientRowId);
      }
      if (existe[0] == 0) {
        LOG.error(
            "actualizarItemEnBd FAIL itemId={} loteId={} tenant={} — fila NO existe en BD",
            fila.clientRowId,
            loteId,
            tenant);
        throw new IllegalStateException("Item no existe en BD: " + fila.clientRowId);
      }
      if (soloSiIaLibre && existe[0] > 0) {
        LOG.warn("actualizarItemEnBd SKIP itemId={} por filtro soloSiIaLibre", fila.clientRowId);
        return false;
      }
    }
    return filas[0] > 0;
  }

  private void actualizarContadoresLote(UUID loteId, UUID tenant, String fase) {
    tx.executeWithoutResult(
        status ->
            entityManager
                .unwrap(Session.class)
                .doWork(
                    connection -> {
                      aplicarTenant(connection, tenant);
                      try (PreparedStatement update =
                          connection.prepareStatement(
                              """
                              UPDATE app.ingesta_lote SET
                                estado = ?,
                                total_filas = (
                                  SELECT count(*)::int FROM app.ingesta_item
                                  WHERE lote_id = ? AND tenant_id = ?),
                                filas_completadas = (
                                  SELECT count(*)::int FROM app.ingesta_item
                                  WHERE lote_id = ? AND tenant_id = ? AND estado = 'COMPLETADO')
                              WHERE id = ? AND tenant_id = ?
                              """)) {
                        update.setString(1, fase);
                        update.setObject(2, loteId);
                        update.setObject(3, tenant);
                        update.setObject(4, loteId);
                        update.setObject(5, tenant);
                        update.setObject(6, loteId);
                        update.setObject(7, tenant);
                        update.executeUpdate();
                      }
                    }));
  }

  private static void aplicarTenant(Connection connection, UUID tenant) throws java.sql.SQLException {
    try (PreparedStatement set =
        connection.prepareStatement("SELECT set_config('app.current_tenant_id', ?, true)")) {
      set.setString(1, tenant == null ? "" : tenant.toString());
      set.execute();
    }
  }

  private Lote cargar(UUID tenantId, UUID loteId) {
    return cargar(tenantId, loteId, null);
  }

  /**
   * Cabecera del lote y sus filas. Con {@code soloFila} trae únicamente esa fila: el worker procesa
   * un item y no necesita el JSON de todo el lote (antes, O(N) por job y O(N²) por lote).
   */
  private Lote cargar(UUID tenantId, UUID loteId, String soloFila) {
    List<?> fase =
        entityManager
            .createNativeQuery(
                "SELECT estado, producto, canton FROM app.ingesta_lote"
                    + " WHERE id = :id AND tenant_id = :tenant AND deleted_at IS NULL")
            .setParameter("id", loteId)
            .setParameter("tenant", tenantId)
            .getResultList();
    if (fase.isEmpty()) {
      return null;
    }
    Object[] cabecera = (Object[]) fase.get(0);
    Lote lote = new Lote(loteId, tenantId);
    lote.fase = String.valueOf(cabecera[0]);
    lote.producto = cabecera[1] == null ? null : String.valueOf(cabecera[1]);
    lote.canton = cabecera[2] == null ? null : String.valueOf(cabecera[2]);
    var consulta =
        entityManager
            .createNativeQuery(
                soloFila == null
                    ? """
                    SELECT CAST(detalle AS text) FROM app.ingesta_item
                    WHERE lote_id = :id AND tenant_id = :tenant
                    ORDER BY orden
                    """
                    : """
                    SELECT CAST(detalle AS text) FROM app.ingesta_item
                    WHERE lote_id = :id AND tenant_id = :tenant AND client_row_id = :fila
                    """)
            .setParameter("id", loteId)
            .setParameter("tenant", tenantId);
    if (soloFila != null) {
      consulta.setParameter("fila", soloFila);
    }
    List<?> rows = consulta.getResultList();
    for (Object row : rows) {
      lote.filas.add(leerFila(String.valueOf(row)));
    }
    return lote;
  }

  private static String estadoItem(Fila fila) {
    if ("ERROR".equals(fila.ocrEstado) || "ERROR".equals(fila.iaEstado)) {
      return "ERROR";
    }
    if ("COMPLETADO".equals(fila.ocrEstado) || "COMPLETADO".equals(fila.iaEstado)) {
      return "COMPLETADO";
    }
    if ("PROCESANDO".equals(fila.ocrEstado)
        || "EN_PROCESO".equals(fila.iaEstado)
        || "CONSOLIDANDO".equals(fila.iaEstado)) {
      return "EN_PROCESO";
    }
    return "PENDIENTE";
  }

  private String json(Fila fila) {
    try {
      ObjectMapper copia = objectMapper.copy();
      copia.setVisibility(
          copia
              .getSerializationConfig()
              .getDefaultVisibilityChecker()
              .withFieldVisibility(JsonAutoDetect.Visibility.ANY));
      return copia.writeValueAsString(fila);
    } catch (JsonProcessingException ex) {
      throw ApiException.badRequest("No se pudo guardar la fila " + fila.clientRowId + ".");
    }
  }

  private Fila leerFila(String json) {
    try {
      ObjectMapper copia = objectMapper.copy();
      copia.setVisibility(
          copia
              .getDeserializationConfig()
              .getDefaultVisibilityChecker()
              .withFieldVisibility(JsonAutoDetect.Visibility.ANY));
      return copia.readValue(json, Fila.class);
    } catch (JsonProcessingException ex) {
      throw ApiException.badRequest("El lote guardado no se puede leer.");
    }
  }

  private static Fila fila(Lote lote, String clientRowId) {
    if (!StringUtils.hasText(clientRowId)) {
      throw ApiException.badRequest("clientRowId es obligatorio.");
    }
    for (Fila fila : lote.filas) {
      if (fila.clientRowId.equals(clientRowId.trim())) {
        return fila;
      }
    }
    throw ApiException.notFound("Fila no encontrada en el lote.");
  }

  private static String tipoDe(Fila fila, String tipo, String nombreArchivo) {
    if (IngestionMode.FISICO_ESCANEADO.name().equals(fila.ingestionMode)) {
      return IngestionMode.EXPEDIENTE_FISICO_ESCANEADO;
    }
    if (!StringUtils.hasText(tipo)) {
      throw ApiException.badRequest("Cada archivo separado necesita un tipo documental.");
    }
    if (StringUtils.hasText(nombreArchivo)
        && nombreArchivo.toLowerCase(Locale.ROOT).contains("papeleta")) {
      return "PAPELETA";
    }
    return tipo.trim();
  }

  private static String mensaje(RuntimeException ex) {
    String texto = ex.getMessage();
    if (!StringUtils.hasText(texto)) {
      return ex.getClass().getSimpleName();
    }
    return recortar(texto, 400);
  }

  private static String recortar(String value, int max) {
    if (value == null || value.length() <= max) {
      return value;
    }
    return value.substring(0, max) + "…";
  }

  private static int porcentaje(Double raw) {
    if (raw == null) {
      return 0;
    }
    double valor = raw <= 1 ? raw * 100 : raw;
    return (int) Math.round(Math.max(0, Math.min(100, valor)));
  }

  private static String semaforoDe(boolean error, boolean legible, int confianza) {
    if (error || !legible || confianza < 70) {
      return "ROJO";
    }
    if (confianza <= 90) {
      return "NARANJA";
    }
    return "VERDE";
  }

  /** ROJO > NARANJA > VERDE > GRIS */
  private static String peor(String actual, String siguiente) {
    return rangoSemaforo(siguiente) > rangoSemaforo(actual)
        ? normSemaforo(siguiente)
        : normSemaforo(actual);
  }

  private static int rangoSemaforo(String color) {
    if ("ROJO".equals(color)) {
      return 3;
    }
    if ("NARANJA".equals(color)) {
      return 2;
    }
    if ("VERDE".equals(color)) {
      return 1;
    }
    return 0;
  }

  private static String normSemaforo(String color) {
    if ("ROJO".equals(color) || "NARANJA".equals(color) || "VERDE".equals(color)) {
      return color;
    }
    return "GRIS";
  }

  private static String shortUuid(UUID id) {
    String raw = id.toString().replace("-", "");
    return raw.substring(0, Math.min(8, raw.length())).toUpperCase();
  }

  private static OffsetDateTime ultimaActualizacion(List<Fila> filas) {
    long maxMs = 0;
    for (Fila fila : filas) {
      long fin = fila.inicioMs + Math.max(0L, fila.duracionMs);
      if (fin > maxMs) {
        maxMs = fin;
      }
    }
    if (maxMs <= 0) {
      return null;
    }
    return OffsetDateTime.ofInstant(Instant.ofEpochMilli(maxMs), ZoneOffset.UTC);
  }

  private static final class Lote {
    private final UUID id;
    private final UUID tenantId;
    private final List<Fila> filas = new ArrayList<>();
    private String fase = "CREADO";
    private String producto;
    private String canton;

    private Lote(UUID id, UUID tenantId) {
      this.id = id;
      this.tenantId = tenantId;
    }

    private void refrescarFaseOcr() {
      boolean corriendo = filas.stream().anyMatch(fila -> "PROCESANDO".equals(fila.ocrEstado));
      if (!corriendo && "OCR".equals(fase)) {
        fase = "OCR_LISTO";
      }
    }

    private void refrescarFaseIa() {
      boolean corriendo = filas.stream().anyMatch(fila -> "EN_PROCESO".equals(fila.iaEstado));
      if (!corriendo) {
        fase = "LISTO";
      }
    }

    private boolean cotejoHabilitado() {
      for (Fila fila : filas) {
        if (filaListaParaCotejo(fila)) {
          return true;
        }
      }
      return false;
    }

    private static boolean filaListaParaCotejo(Fila fila) {
      synchronized (fila) {
        if ("ERROR".equals(fila.ocrEstado)) {
          return false;
        }
        if ("PROCESANDO".equals(fila.ocrEstado)) {
          return false;
        }
        if (fila.expedienteId == null || fila.archivos.isEmpty()) {
          return false;
        }
        if ("EN_PROCESO".equals(fila.iaEstado)
            || "COMPLETADO".equals(fila.iaEstado)
            || "OK".equals(fila.iaEstado)) {
          return false;
        }
        if (!"LISTO".equals(fila.ocrEstado) && !"COMPLETADO".equals(fila.ocrEstado)) {
          return false;
        }
        if ("VERDE".equals(fila.semaforo) || "NARANJA".equals(fila.semaforo)) {
          return true;
        }
        return "LISTO".equals(fila.ocrEstado) || "COMPLETADO".equals(fila.ocrEstado);
      }
    }

    private LoteStatus snapshot(int encolados, int iaEncolados) {
      int verdes = 0;
      int naranjas = 0;
      int rojos = 0;
      int listas = 0;
      List<FilaStatus> estados = new ArrayList<>();
      for (Fila fila : filas) {
        synchronized (fila) {
          if ("VERDE".equals(fila.semaforo)) {
            verdes++;
            listas++;
          } else if ("NARANJA".equals(fila.semaforo)) {
            naranjas++;
            listas++;
          } else if ("ROJO".equals(fila.semaforo)) {
            rojos++;
          }
          estados.add(fila.status());
        }
      }
      return new LoteStatus(
          id,
          fase,
          filas.size(),
          listas,
          verdes,
          naranjas,
          rojos,
          cotejoHabilitado(),
          estados,
          encolados,
          iaEncolados);
    }
  }

  static final class Fila {
    private String clientRowId;
    private String productCode;
    private String canton;
    private String ingestionMode;
    private String codigo;
    private String cliente;
    private String clienteIdentificacion;
    private UUID borradorId;
    private UUID expedienteId;
    private String ocrEstado = "PENDIENTE";
    private String semaforo = "GRIS";
    private int confianza;
    private String observaciones;
    private String iaEstado = "PENDIENTE";
    private String iaResumen;
    private String iaErrorCodigo;
    private String iaMensajeUsuario;
    private long inicioMs;
    private long duracionMs;
    private long ocrDuracionMs;
    private long iaInicioMs;
    private final List<Archivo> archivos = new ArrayList<>();
    /** Requisitos obligatorios del producto y cantón que aún no tienen documento. */
    private List<String> faltantes = new ArrayList<>();

    Fila() {
      this.clientRowId = null;
      this.productCode = null;
      this.canton = null;
      this.ingestionMode = null;
    }

    private Fila(String clientRowId, String codigo, String productCode, String canton, String ingestionMode) {
      this.clientRowId = clientRowId;
      this.codigo = codigo;
      this.productCode = productCode;
      this.canton = canton;
      this.ingestionMode = ingestionMode;
    }

    private void cerrarOcr(List<String> faltantes) {
      if (archivos.isEmpty()) {
        ocrEstado = "PENDIENTE";
        semaforo = "GRIS";
        return;
      }
      String color = "VERDE";
      int suma = 0;
      List<String> notas = new ArrayList<>();
      int procesables = 0;
      for (Archivo archivo : archivos) {
        if (esFalloSubida(archivo)) {
          continue;
        }
        procesables++;
        color = peor(color, archivo.semaforo);
        suma += archivo.confianza;
        if (StringUtils.hasText(archivo.mensaje)) {
          notas.add(archivo.nombre + ": " + archivo.mensaje);
        }
      }
      if (procesables == 0) {
        ocrEstado = "ERROR";
        semaforo = "ROJO";
        return;
      }
      this.faltantes = faltantes == null ? new ArrayList<>() : new ArrayList<>(faltantes);
      if (faltantes != null && !faltantes.isEmpty()) {
        if (!"ROJO".equals(color)) {
          color = "NARANJA";
        }
        notas.add("Falta documento requerido: " + String.join(", ", faltantes));
      }
      ocrEstado = "LISTO";
      semaforo = color;
      confianza = suma / procesables;
      observaciones = notas.isEmpty() ? null : recortar(String.join(" · ", notas), 800);
      if (inicioMs > 0 && ocrDuracionMs == 0) {
        ocrDuracionMs = Math.max(0, System.currentTimeMillis() - inicioMs);
      }
    }

    private String textoConsolidado() {
      StringBuilder texto = new StringBuilder();
      for (Archivo archivo : archivos) {
        if (!StringUtils.hasText(archivo.texto)) {
          continue;
        }
        texto.append("=== DOCUMENTO: ").append(archivo.tipo).append(" ===\n");
        texto.append(archivo.texto.trim()).append("\n\n");
      }
      return texto.toString().trim();
    }

    private FilaStatus status() {
      List<ArchivoStatus> items = new ArrayList<>();
      for (Archivo archivo : archivos) {
        items.add(archivo.status());
      }
      return new FilaStatus(
          clientRowId,
          borradorId,
          expedienteId,
          codigo,
          productCode,
          canton,
          ingestionMode,
          ocrEstado,
          semaforo,
          confianza,
          observaciones,
          iaEstado,
          iaResumen,
          items,
          inicioMs,
          ocrDuracionMs,
          iaInicioMs,
          duracionMs,
          iaErrorCodigo,
          iaMensajeUsuario,
          faltantes == null ? List.of() : List.copyOf(faltantes),
          progresoDe(ocrEstado, iaEstado));
    }
  }

  /**
   * Avance del expediente 0–100 para la barra de la UI: OCR hasta el 50 %, cotejo IA hasta el 100 %.
   * Solo lectura: no cambia estados.
   */
  static int progresoDe(String ocrEstado, String iaEstado) {
    if ("COMPLETADO".equals(iaEstado) || "OK".equals(iaEstado)) {
      return 100;
    }
    if ("EN_PROCESO".equals(iaEstado)) {
      return 75;
    }
    if ("COMPLETADO".equals(ocrEstado) || "LISTO".equals(ocrEstado)) {
      return 50;
    }
    if ("PROCESANDO".equals(ocrEstado)) {
      return 25;
    }
    return 0;
  }

  private static final class Archivo {
    private String fileId;
    private String nombre;
    private String tipo;
    private String semaforo = "GRIS";
    private int confianza;
    private boolean legible;
    private String mensaje;
    @JsonIgnore private String texto;
    private boolean ocrListo;
    /** Se miden una vez, al subir o separar: metadatosArchivo no recarga el PDF en cada consulta. */
    private Integer paginas;
    private Long tamanoBytes;

    private Archivo() {
      this.fileId = null;
      this.nombre = null;
      this.tipo = null;
    }

    private Archivo(String fileId, String nombre, String tipo) {
      this.fileId = fileId;
      this.nombre = nombre;
      this.tipo = tipo;
    }

    private static Archivo nuevo(String fileId, String nombre, String tipo) {
      return new Archivo(fileId, nombre, tipo);
    }


    private void reset() {
      semaforo = "GRIS";
      confianza = 0;
      legible = false;
      mensaje = null;
      texto = null;
      ocrListo = false;
    }

    private void fallo(String error) {
      legible = false;
      confianza = 0;
      mensaje = error;
      semaforo = "ROJO";
      ocrListo = false;
    }

    private ArchivoStatus status() {
      return new ArchivoStatus(
          fileId, nombre, tipo, semaforo, confianza, legible, mensaje, recortar(texto, TEXTO_PREVIEW));
    }
  }
}
