package com.lexia.api.modules.expedientes.documentos;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.actos.ActoNotarialService;
import com.lexia.api.modules.actos.ActosDtos.ActoNotarialRespuestaDTO;
import com.lexia.api.modules.actos.ActosDtos.DocumentoRequeridoDTO;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.ActualizarTipoRequest;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.BorradorResponse;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.CrearBorradorRequest;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.DocumentoRequisitoItem;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.DocumentoCargadoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.DocumentoOcrResultadoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.IniciarProcesamientoResponse;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.PrevalidacionDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.PrevalidacionDocumentoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.TipoActualizadoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.TipoPermitidoDTO;
import java.io.IOException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Lazy;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.multipart.MultipartFile;
import com.lexia.api.modules.expedientes.reglas.ProductoBiessService;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService;

/**
 * Carga y tipificación (paso 2). Al iniciar procesamiento dispara Azure→Gemini vía {@link
 * ProcesamientoDocumentalService}; el FE hace poll de {@link #obtenerPrevalidacion}.
 */
@Service
public class CargaDocumentoService {

  private static final Logger LOG = LoggerFactory.getLogger(CargaDocumentoService.class);
  private static final long MAX_BYTES = 25L * 1024 * 1024;
  private static final Set<String> ALLOWED_EXT =
      Set.of("pdf", "jpg", "jpeg", "png", "tiff", "tif");

  private final ActoNotarialService actoNotarialService;
  private final ProcesamientoDocumentalService procesamientoDocumentalService;
  private final DocumentoTextoOcrRepository ocrRepository;
  private final ProductoBiessService productos;
  private final ExpedienteBorradorStore borradores;
  private final CaseDocumentoStore caseDocs;
  private final ObjectProvider<RevisionMinutaTerceroService> revisionMinutaTercero;
  private final Map<String, DraftExpediente> drafts = new ConcurrentHashMap<>();

  /**
   * Horas sin uso tras las que un borrador sale de memoria con sus archivos. Antes no salía nunca
   * (solo al reiniciar). Lo que no se promovió se pierde, igual que en un reinicio.
   */
  @Value("${lexia.expedientes.borrador-ttl-horas:24}")
  private long borradorTtlHoras = 24;

  public CargaDocumentoService(
      ActoNotarialService actoNotarialService,
      @Lazy ProcesamientoDocumentalService procesamientoDocumentalService,
      DocumentoTextoOcrRepository ocrRepository,
      ProductoBiessService productos,
      ExpedienteBorradorStore borradores,
      CaseDocumentoStore caseDocs,
      ObjectProvider<RevisionMinutaTerceroService> revisionMinutaTercero) {
    this.actoNotarialService = actoNotarialService;
    this.procesamientoDocumentalService = procesamientoDocumentalService;
    this.ocrRepository = ocrRepository;
    this.productos = productos;
    this.borradores = borradores;
    this.caseDocs = caseDocs;
    this.revisionMinutaTercero = revisionMinutaTercero;
  }

  public BorradorResponse crearBorrador(String idActo) {
    return crearBorrador(new CrearBorradorRequest(idActo, null, null));
  }

  /** Saca de memoria los borradores sin uso en {@link #borradorTtlHoras}. */
  @Scheduled(fixedDelayString = "${lexia.expedientes.borrador-purga-ms:600000}")
  public void purgarBorradoresInactivos() {
    purgarBorradoresInactivos(System.currentTimeMillis());
  }

  /** Métrica lexia.memoria.borradores. */
  public int borradoresEnMemoria() {
    return drafts.size();
  }

  /** Métrica lexia.memoria.borradores.bytes: archivos de borrador retenidos en RAM. */
  public long bytesBorradoresEnMemoria() {
    long total = 0;
    for (DraftExpediente draft : drafts.values()) {
      synchronized (draft.documentos()) {
        for (StoredDoc doc : draft.documentos().values()) {
          total += doc.bytes() == null ? 0 : doc.bytes().length;
        }
      }
    }
    return total;
  }

  int purgarBorradoresInactivos(long ahoraMs) {
    long limite = ahoraMs - Math.max(1, borradorTtlHoras) * 3_600_000L;
    int antes = drafts.size();
    drafts.values().removeIf(draft -> draft.ultimoUsoMs() < limite);
    int purgados = antes - drafts.size();
    if (purgados > 0) {
      LOG.info("Borradores en memoria purgados={} quedan={}", purgados, drafts.size());
    }
    return purgados;
  }

  public BorradorResponse crearBorrador(CrearBorradorRequest request) {
    String productCode =
        request.productCode() == null || request.productCode().isBlank()
            ? null
            : request.productCode().trim();
    String idActo =
        request.idActo() == null || request.idActo().isBlank() ? null : request.idActo().trim();
    String canton =
        request.canton() == null || request.canton().isBlank() ? null : request.canton().trim();
    if (productCode == null && idActo == null) {
      throw ApiException.badRequest("Debes enviar productCode o idActo.");
    }
    AuthPrincipal auth = AuthContext.require();
    if (productCode != null) {
      productos.requireProducto(auth.tenantId(), productCode);
    } else {
      actoNotarialService.obtenerRequisitosPorActo(idActo);
    }
    IngestionMode ingestionMode = IngestionMode.from(request.ingestionMode());
    UUID generated =
        borradores.insert(
            auth.tenantId(),
            idActo,
            productCode,
            canton,
            ingestionMode.name(),
            auth.userId());
    String id = generated.toString();
    DraftExpediente nuevo = new DraftExpediente(id, idActo, productCode, canton, ingestionMode);
    nuevo.asignarTenant(auth.tenantId());
    drafts.put(id, nuevo);
    LOG.info("Borrador persistido id={} tenant={}", id, auth.tenantId());
    return new BorradorResponse(id, idActo, "BORRADOR", productCode, ingestionMode.name());
  }

  /**
   * Tipos que se pueden asignar a un documento (clasificación, selector, PATCH): el catálogo
   * completo de escrituración del tenant más los requisitos del producto, no solo estos. OTRO no va
   * en la lista (siempre se acepta, con descripción).
   */
  /**
   * Mismo catálogo que {@link #tiposPermitidos} para clasificar antes de crear el expediente (lote):
   * catálogo del tenant más requisitos del producto y cantón. Sin producto, lista vacía.
   */
  public List<TipoPermitidoDTO> tiposDeProducto(String productCode, String canton) {
    if (!StringUtils.hasText(productCode)) {
      return List.of();
    }
    return tiposDe(
        AuthContext.require().tenantId(), productCode.trim(), canton, IngestionMode.DIGITAL_SEPARADO, null);
  }

  public List<TipoPermitidoDTO> tiposPermitidos(String idExpediente) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official != null) {
      return tiposDe(
          official.tenantId(), official.productCode(), official.canton(), official.ingestionMode(), null);
    }
    DraftExpediente draft = requireDraft(idExpediente);
    return tiposDe(
        draft.tenantId(), draft.productCode(), draft.canton(), draft.ingestionMode(), draft.idActo());
  }

  /**
   * Requisitos del borrador o expediente (producto + cantón + condiciones confirmadas): la misma
   * resolución para wizard, ficha, IA, EJD.V1 e ingesta.
   */
  public RequisitosService.Resolucion requisitosAplicables(String idExpediente) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official != null) {
      return productos.resolverRequisitos(
          official.tenantId(), official.caseId(), official.productCode(), official.canton());
    }
    DraftExpediente draft = requireDraft(idExpediente);
    UUID tenant = draft.tenantId() != null ? draft.tenantId() : AuthContext.require().tenantId();
    return productos.resolverRequisitos(tenant, uuidONull(draft.id()), draft.productCode(), draft.canton());
  }

  private static DocumentoCargadoDTO conCompareciente(DocumentoCargadoDTO d, UUID compareciente) {
    if (compareciente == null) {
      return d;
    }
    return new DocumentoCargadoDTO(
        d.idDocumento(),
        d.nombreOriginal(),
        d.tamano(),
        d.codigoTipoDocumento(),
        d.tipoSugerido(),
        d.clasificacionEstado(),
        d.clasificacionOrigen(),
        d.subidoPor(),
        d.subidoEn(),
        d.observacion(),
        d.descripcionTipo(),
        compareciente.toString());
  }

  /**
   * Liga un documento del borrador o expediente a un compareciente (null desliga). El servicio de
   * comparecientes ya comprobó que la persona es de este expediente. 404 si el documento no está.
   */
  public void ligarCompareciente(String idExpediente, String idDocumento, UUID comparecienteId) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official != null) {
      caseDocs.ligarCompareciente(official, idDocumento, comparecienteId);
      return;
    }
    DraftExpediente draft = requireDraft(idExpediente);
    if (!draft.documentos().containsKey(idDocumento)) {
      throw ApiException.notFound("Documento no encontrado: " + idDocumento);
    }
    if (comparecienteId == null) {
      draft.comparecientes().remove(idDocumento);
    } else {
      draft.comparecientes().put(idDocumento, comparecienteId);
    }
  }

  /** Id de documento → compareciente (borrador o expediente). */
  public Map<String, UUID> comparecientesPorDocumento(String idExpediente) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official != null) {
      return caseDocs.comparecientesPorDocumento(official);
    }
    DraftExpediente draft = borradorONull(idExpediente);
    return draft == null ? Map.of() : Map.copyOf(draft.comparecientes());
  }

  /**
   * Borrador o expediente del tenant de la sesión (otro tenant → 404). {@code persistido}: true si
   * es un expediente oficial.
   */
  public record ContextoExpediente(
      UUID tenantId, UUID expedienteId, String productCode, String canton, boolean persistido) {}

  public ContextoExpediente contexto(String idExpediente) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(oficialDeBorrador(idExpediente));
    if (official != null) {
      return new ContextoExpediente(
          official.tenantId(), official.caseId(), official.productCode(), official.canton(), true);
    }
    DraftExpediente draft = requireDraft(idExpediente);
    UUID tenant = draft.tenantId() != null ? draft.tenantId() : AuthContext.require().tenantId();
    UUID id = uuidONull(draft.id());
    if (id == null) {
      throw ApiException.notFound("Expediente no encontrado.");
    }
    return new ContextoExpediente(tenant, id, draft.productCode(), draft.canton(), false);
  }

  /** Borrador ya promovido → id de su legal_case; cualquier otro id pasa tal cual. */
  private String oficialDeBorrador(String idExpediente) {
    UUID id = parseUuid(idExpediente);
    AuthPrincipal auth = AuthContext.get();
    if (id == null || auth == null || auth.tenantId() == null) {
      return idExpediente;
    }
    return borradores
        .find(id, auth.tenantId())
        .map(ExpedienteBorrador::getPromotedCaseId)
        .map(UUID::toString)
        .orElse(idExpediente);
  }

  private static UUID uuidONull(String id) {
    try {
      return id == null ? null : UUID.fromString(id.trim());
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private List<TipoPermitidoDTO> tiposDe(
      UUID tenantId,
      String productCode,
      String canton,
      IngestionMode ingestionMode,
      String idActo) {
    if (ingestionMode.isFisicoEscaneado()) {
      return List.of(
          new TipoPermitidoDTO(
              IngestionMode.EXPEDIENTE_FISICO_ESCANEADO,
              IngestionMode.EXPEDIENTE_FISICO_ESCANEADO_LABEL));
    }
    if (StringUtils.hasText(productCode)) {
      Map<String, TipoPermitidoDTO> byCode = new LinkedHashMap<>();
      UUID tenant = tenantId;
      if (tenant == null && AuthContext.get() != null) {
        tenant = AuthContext.get().tenantId();
      }
      List<RequisitosService.TipoDocumental> catalogo = productos.catalogoTipos(tenant);
      for (RequisitosService.TipoDocumental tipo : catalogo == null ? List.<RequisitosService.TipoDocumental>of() : catalogo) {
        byCode.putIfAbsent(tipo.codigo(), new TipoPermitidoDTO(tipo.codigo(), tipo.nombre()));
      }
      for (DocumentoRequisitoItem item : productos.detalle(productCode, canton).requisitos()) {
        String code = item.documentTypeCode();
        if (!StringUtils.hasText(code) || byCode.containsKey(code)) {
          continue;
        }
        String nombre =
            StringUtils.hasText(item.description()) ? item.description() : code;
        byCode.put(code, new TipoPermitidoDTO(code, nombre));
      }
      return List.copyOf(byCode.values());
    }
    if (!StringUtils.hasText(idActo)) {
      return List.of();
    }
    ActoNotarialRespuestaDTO requisitos = actoNotarialService.obtenerRequisitosPorActo(idActo);
    List<DocumentoRequeridoDTO> docs =
        requisitos.documentos() == null ? List.of() : requisitos.documentos();
    return docs.stream()
        .map(d -> new TipoPermitidoDTO(d.codigoDocumento(), d.nombre()))
        .toList();
  }

  public List<DocumentoCargadoDTO> listarDocumentos(String idExpediente) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official != null) {
      return caseDocs.listar(official);
    }
    DraftExpediente draft = requireDraft(idExpediente);
    return draft.documentos().values().stream()
        .map(doc -> conCompareciente(
            doc.toDto(draft.clasificaciones().get(doc.idDocumento())),
            draft.comparecientes().get(doc.idDocumento())))
        .toList();
  }

  public DocumentoCargadoDTO subir(String idExpediente, MultipartFile file) {
    return subir(idExpediente, file, null, null);
  }

  /**
   * {@code codigoTipo}: casilla con tipo fijo (p. ej. minuta de tercero); solo en expediente
   * persistido y si el producto lo admite. Se valida antes de leer el archivo.
   */
  public DocumentoCargadoDTO subir(
      String idExpediente, MultipartFile file, String codigoTipo, String observacion) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    boolean conTipo = StringUtils.hasText(codigoTipo);
    if (observacion != null && observacion.trim().length() > 500) {
      throw ApiException.badRequest("La observación admite hasta 500 caracteres.");
    }
    if (official != null) {
      if (conTipo) {
        exigirTipoPermitido(idExpediente, codigoTipo.trim());
      }
      byte[] bytes = readBytes(file, official.ingestionMode());
      String original = originalName(file);
      String mime = mimeDeExtension(extensionOf(original));
      String tipoFijo = conTipo ? codigoTipo.trim() : null;
      DocumentoCargadoDTO subido = caseDocs.subir(official, original, mime, bytes, tipoFijo, observacion);
      // EJ-3: solo minuta de tercero (no SOPORTE_INGRESOS). Tras commit de la carga.
      if (LegalDocument.TIPO_MINUTA_TERCERO.equals(subido.codigoTipoDocumento())) {
        RevisionMinutaTerceroService revision = revisionMinutaTercero.getIfAvailable();
        if (revision != null) {
          revision.revisarTrasSubida(
              official.tenantId(),
              official.caseId(),
              UUID.fromString(subido.idDocumento()),
              bytes,
              mime);
        }
      }
      return subido;
    }
    if (conTipo) {
      throw ApiException.badRequest("Guarda el expediente antes de cargar en esta casilla.");
    }
    DraftExpediente draft = requireDraft(idExpediente);
    if (draft.locked()) {
      throw ApiException.conflict("Los documentos ya están en procesamiento y no se pueden modificar.");
    }
    if (file == null || file.isEmpty()) {
      throw ApiException.badRequest("Archivo vacío.");
    }
    if (file.getSize() > MAX_BYTES) {
      throw ApiException.badRequest("El archivo supera el máximo de 25 MB.");
    }
    String original =
        StringUtils.hasText(file.getOriginalFilename()) ? file.getOriginalFilename() : "archivo";
    String ext = extensionOf(original);
    if (!ALLOWED_EXT.contains(ext)) {
      throw ApiException.badRequest("Formato no permitido. Usa PDF, JPG, PNG o TIFF.");
    }
    boolean fisico = draft.ingestionMode().isFisicoEscaneado();
    if (fisico && !"pdf".equals(ext)) {
      throw ApiException.badRequest("En modo físico escaneado solo se admite un PDF.");
    }

    byte[] bytes;
    try {
      bytes = file.getBytes();
    } catch (IOException e) {
      throw ApiException.badRequest("No se pudo leer el archivo.");
    }
    exigirFirma(ext, bytes);

    String idDoc = "DOC-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);
    StoredDoc stored =
        new StoredDoc(
            idDoc,
            original,
            file.getSize(),
            formatSize(file.getSize()),
            mimeDeExtension(ext),
            bytes,
            fisico ? IngestionMode.EXPEDIENTE_FISICO_ESCANEADO : null);
    draft.documentos().put(idDoc, stored);
    return stored.toDto();
  }

  /**
   * Estado de clasificación de un documento del borrador; vacío si {@code sessionId} no es un
   * borrador, el documento no está o el modo es escaneado (tipo fijo).
   */
  public Optional<CaseDocumentoStore.ClasificacionActual> clasificacionActualBorrador(
      String sessionId, String fileId) {
    DraftExpediente draft = borradorONull(sessionId);
    if (draft == null || draft.ingestionMode().isFisicoEscaneado()) {
      return Optional.empty();
    }
    StoredDoc doc = draft.documentos().get(fileId);
    if (doc == null) {
      return Optional.empty();
    }
    return Optional.of(
        new CaseDocumentoStore.ClasificacionActual(
            doc.codigoTipoDocumento(), draft.tipoFijadoPorUsuario(doc)));
  }

  /**
   * Mismo criterio que {@link LegalDocument#registrarClasificacionAuto}: asigna solo si
   * {@code asignar} y el tipo no lo fijó el usuario (se revisa de nuevo bajo el lock del mapa).
   *
   * @return tipo vigente del documento tras aplicar.
   */
  public String aplicarClasificacionBorrador(
      String sessionId,
      String fileId,
      String tipo,
      BigDecimal confianza,
      String modelo,
      String estado,
      boolean asignar,
      String descripcion) {
    DraftExpediente draft = requireDraft(sessionId);
    synchronized (draft.documentos()) {
      StoredDoc doc = draft.documentos().get(fileId);
      if (doc == null) {
        throw ApiException.notFound("Documento no encontrado: " + fileId);
      }
      ClasificacionBorrador previa = draft.clasificaciones().get(fileId);
      boolean fijado = draft.tipoFijadoPorUsuario(doc);
      boolean asigna = asignar && !fijado;
      if (asigna) {
        doc = doc.withTipo(tipo, descripcion);
        draft.documentos().put(fileId, doc);
      }
      String origen =
          asigna ? LegalDocument.ORIGEN_AUTO : (previa == null ? null : previa.origen());
      draft.clasificaciones()
          .put(fileId, new ClasificacionBorrador(tipo, confianza, origen, estado, modelo, Instant.now()));
      return doc.codigoTipoDocumento();
    }
  }

  public void registrarErrorClasificacionBorrador(String sessionId, String fileId, String modelo) {
    DraftExpediente draft = requireDraft(sessionId);
    draft.clasificaciones()
        .compute(
            fileId,
            (id, previa) ->
                new ClasificacionBorrador(
                    previa == null ? null : previa.tipoSugerido(),
                    previa == null ? null : previa.confianza(),
                    previa == null ? null : previa.origen(),
                    LegalDocument.ESTADO_ERROR,
                    modelo,
                    Instant.now()));
  }

  /** Para la promoción: la clasificación de cada documento del borrador (id DOC-xxxx). */
  public Map<String, ClasificacionBorrador> clasificacionesDelBorrador(String draftId) {
    DraftExpediente draft = borradorONull(draftId);
    return draft == null ? Map.of() : Map.copyOf(draft.clasificaciones());
  }

  /** {@code null} si no es un borrador del tenant: aquí no es un error, es "no aplica". */
  private DraftExpediente borradorONull(String sessionId) {
    if (caseDocs.context(sessionId) != null) {
      return null;
    }
    try {
      return requireDraft(sessionId);
    } catch (ApiException e) {
      if (e.getStatus() != org.springframework.http.HttpStatus.NOT_FOUND) {
        throw e;
      }
      return null;
    }
  }

  /**
   * El id debe ser un expediente o un borrador del tenant de la sesión. Si no, 404 (no se revela si
   * existe en otro tenant).
   */
  public void exigirSesionDelTenant(String sessionId) {
    if (caseDocs.context(sessionId) != null) {
      return;
    }
    requireDraft(sessionId);
  }

  /** {@code true} si el id es un expediente persistido del tenant (no un borrador). */
  public boolean esExpedientePersistido(String idExpediente) {
    return caseDocs.isCase(idExpediente);
  }

  /** Versión vigente del documento en un expediente persistido; {@code null} en un borrador. */
  public Integer versionActual(String sessionId, String fileId) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(sessionId);
    return official == null ? null : caseDocs.versionActual(official, fileId);
  }

  /** Lookup bytes del borrador (sessionId = idExpediente). */
  public StoredDoc requireStoredDoc(String sessionId, String fileId) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(sessionId);
    if (official != null) {
      return caseDocs.requireStoredDoc(official, fileId);
    }
    DraftExpediente draft = requireDraft(sessionId);
    StoredDoc doc = draft.documentos().get(fileId);
    if (doc == null) {
      throw ApiException.notFound("Documento no encontrado: " + fileId);
    }
    return doc;
  }

  /**
   * Re-subida OCR (LoadDocuments): reemplaza bytes sin re-procesar el resto.
   * Permitido aunque el borrador esté locked (pantalla OCR review).
   */
  public StoredDoc reemplazarArchivoOcr(
      String sessionId, String fileId, MultipartFile file, String tipoDocumento) {
    return guardarReemplazo(prepararReemplazo(sessionId, fileId, file, tipoDocumento));
  }

  /**
   * Reemplazo validado pero todavía sin persistir: archivo leído, formato y modo revisados, tipo del
   * cliente resuelto al catálogo. El OCR y la clasificación se hacen sobre {@link
   * ReemplazoPreparado#candidato()} antes de decidir si se guarda.
   */
  public ReemplazoPreparado prepararReemplazo(
      String sessionId, String fileId, MultipartFile file, String tipoDocumento) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(sessionId);
    if (official != null) {
      // 404 si el documento no es de este expediente; además trae el tipo vigente.
      String tipoActual = caseDocs.clasificacionActual(official, fileId).docType();
      byte[] bytes = readBytes(file, official.ingestionMode());
      boolean escaneado = official.ingestionMode().isFisicoEscaneado();
      String tipoCliente =
          escaneado ? null : tipoDelCliente(sessionId, fileId, tipoDocumento).orElse(null);
      String tipoFinal =
          escaneado
              ? IngestionMode.EXPEDIENTE_FISICO_ESCANEADO
              : (tipoCliente != null ? tipoCliente : tipoActual);
      return new ReemplazoPreparado(
          sessionId,
          fileId,
          originalName(file),
          mimeDeExtension(extensionOf(originalName(file))),
          bytes,
          formatSize(bytes.length),
          tipoCliente,
          tipoActual,
          tipoFinal,
          escaneado,
          true);
    }
    DraftExpediente draft = requireDraft(sessionId);
    StoredDoc existing = draft.documentos().get(fileId);
    if (existing == null) {
      throw ApiException.notFound("Documento no encontrado: " + fileId);
    }
    if (file == null || file.isEmpty()) {
      throw ApiException.badRequest("Archivo vacío.");
    }
    if (file.getSize() > MAX_BYTES) {
      throw ApiException.badRequest("El archivo supera el máximo de 25 MB.");
    }
    String original =
        StringUtils.hasText(file.getOriginalFilename())
            ? file.getOriginalFilename()
            : existing.nombreOriginal();
    String ext = extensionOf(original);
    if (!ALLOWED_EXT.contains(ext)) {
      throw ApiException.badRequest("Formato no permitido. Usa PDF, JPG, PNG o TIFF.");
    }
    boolean fisico = draft.ingestionMode().isFisicoEscaneado();
    if (fisico && !"pdf".equals(ext)) {
      throw ApiException.badRequest("En modo físico escaneado solo se admite un PDF.");
    }
    byte[] bytes;
    try {
      bytes = file.getBytes();
    } catch (IOException e) {
      throw ApiException.badRequest("No se pudo leer el archivo.");
    }
    exigirFirma(ext, bytes);
    String tipoCliente =
        fisico ? null : tipoDelCliente(sessionId, fileId, tipoDocumento).orElse(null);
    String tipoFinal =
        fisico
            ? IngestionMode.EXPEDIENTE_FISICO_ESCANEADO
            : (tipoCliente != null ? tipoCliente : existing.codigoTipoDocumento());
    return new ReemplazoPreparado(
        sessionId,
        fileId,
        original,
        mimeDeExtension(ext),
        bytes,
        formatSize(file.getSize()),
        tipoCliente,
        existing.codigoTipoDocumento(),
        tipoFinal,
        fisico,
        false);
  }

  /** Persiste un reemplazo ya validado: versión N+1 (expediente) o el documento del borrador. */
  public StoredDoc guardarReemplazo(ReemplazoPreparado p) {
    if (p.expediente()) {
      CaseDocumentoStore.CaseFileContext official = caseDocs.context(p.sessionId());
      if (official == null) {
        throw ApiException.notFound("Expediente no encontrado: " + p.sessionId());
      }
      return caseDocs.reemplazar(official, p.fileId(), p.nombre(), p.mime(), p.bytes(), p.tipoCliente());
    }
    DraftExpediente draft = requireDraft(p.sessionId());
    if (!draft.documentos().containsKey(p.fileId())) {
      throw ApiException.notFound("Documento no encontrado: " + p.fileId());
    }
    StoredDoc previo = draft.documentos().get(p.fileId());
    StoredDoc replaced =
        p.candidato().withTipo(p.tipoFinal(), previo == null ? null : previo.descripcion());
    draft.documentos().put(p.fileId(), replaced);
    draft.ocrResultados().remove(p.fileId());
    if (!p.escaneado() && !java.util.Objects.equals(p.tipoFinal(), p.tipoActual())) {
      draft.marcarManual(p.fileId());
    }
    return replaced;
  }

  /**
   * Tipo que manda el cliente en analyze-single/batch. Se valida contra el catálogo del expediente:
   * una etiqueta se guarda como su código y un texto que no es del catálogo no se asigna ni marca
   * MANUAL.
   */
  public void actualizarTipoDocumentoLibre(String sessionId, String fileId, String tipo) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(sessionId);
    if (official != null) {
      if (official.ingestionMode().isFisicoEscaneado()) {
        caseDocs.actualizarTipo(official, fileId, IngestionMode.EXPEDIENTE_FISICO_ESCANEADO);
        return;
      }
      tipoDelCliente(sessionId, fileId, tipo)
          .ifPresent(codigo -> caseDocs.actualizarTipo(official, fileId, codigo));
      return;
    }
    DraftExpediente draft = requireDraft(sessionId);
    StoredDoc doc = draft.documentos().get(fileId);
    if (doc == null) {
      throw ApiException.notFound("Documento no encontrado: " + fileId);
    }
    if (draft.ingestionMode().isFisicoEscaneado()) {
      // El tipo compuesto es fijo en modo físico; se ignora cualquier clasificación externa.
      draft.documentos().put(fileId, doc.withTipo(IngestionMode.EXPEDIENTE_FISICO_ESCANEADO));
      return;
    }
    Optional<String> codigo = tipoDelCliente(sessionId, fileId, tipo);
    if (codigo.isEmpty()) {
      return;
    }
    draft.documentos().put(fileId, doc.withTipo(codigo.get()));
    draft.marcarManual(fileId);
  }

  /**
   * Código del catálogo para lo que mandó el cliente: el código tal cual o su etiqueta (sin
   * distinguir mayúsculas ni tildes). Vacío si no manda nada o no corresponde a ningún tipo. Sin
   * catálogo (producto sin requisitos) se acepta tal cual, igual que en el PATCH.
   */
  Optional<String> tipoDelCliente(String idExpediente, String fileId, String tipo) {
    if (!StringUtils.hasText(tipo)) {
      return Optional.empty();
    }
    String valor = tipo.trim();
    if (LegalDocument.TIPO_OTRO.equals(valor)) {
      // OTRO necesita descripción: solo se asigna por el PATCH de tipo, nunca por este camino.
      return Optional.empty();
    }
    List<TipoPermitidoDTO> catalogo = tiposPermitidos(idExpediente);
    if (catalogo.isEmpty()) {
      return Optional.of(valor);
    }
    for (TipoPermitidoDTO permitido : catalogo) {
      if (valor.equals(permitido.codigo())) {
        return Optional.of(permitido.codigo());
      }
    }
    String buscado = comparable(valor);
    for (TipoPermitidoDTO permitido : catalogo) {
      if (buscado.equals(comparable(permitido.codigo()))
          || buscado.equals(comparable(permitido.nombre()))) {
        return Optional.of(permitido.codigo());
      }
    }
    // Sin el valor: es texto libre del cliente.
    LOG.warn("Tipo documental del cliente fuera del catálogo doc={}; no se asigna", fileId);
    return Optional.empty();
  }

  private static String comparable(String texto) {
    if (texto == null) {
      return "";
    }
    String sinTildes =
        java.text.Normalizer.normalize(texto.trim(), java.text.Normalizer.Form.NFD)
            .replaceAll("\\p{M}", "");
    return sinTildes.replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
  }

  /**
   * Tipo provisional (ingesta masiva, heurística de nombre): no bloquea la clasificación IA tras OCR.
   */
  public TipoActualizadoDTO asignarTipoHeuristico(
      String idExpediente, String idDocumento, String codigoTipo) {
    if (!StringUtils.hasText(codigoTipo)) {
      throw ApiException.badRequest("Tipo documental requerido.");
    }
    String codigo = codigoTipo.trim();
    exigirTipoPermitido(idExpediente, codigo);
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official != null) {
      return caseDocs.asignarTipoHeuristico(official, idDocumento, codigo);
    }
    DraftExpediente draft = requireDraft(idExpediente);
    if (draft.locked()) {
      throw ApiException.conflict("Los documentos ya están en procesamiento y no se pueden modificar.");
    }
    StoredDoc doc = draft.documentos().get(idDocumento);
    if (doc == null) {
      throw ApiException.notFound("Documento no encontrado: " + idDocumento);
    }
    if (draft.ingestionMode().isFisicoEscaneado()) {
      draft.documentos().put(idDocumento, doc.withTipo(IngestionMode.EXPEDIENTE_FISICO_ESCANEADO));
      return new TipoActualizadoDTO(
          idDocumento, IngestionMode.EXPEDIENTE_FISICO_ESCANEADO, "CLASIFICADO");
    }
    draft.documentos().put(idDocumento, doc.withTipo(codigo));
    draft.marcarHeuristica(idDocumento);
    return new TipoActualizadoDTO(idDocumento, codigo, "PENDIENTE");
  }

  public TipoActualizadoDTO actualizarTipo(
      String idExpediente, String idDocumento, ActualizarTipoRequest body) {
    String codigo = body.codigoTipoDocumento().trim();
    String descripcion = LegalDocument.descripcionOtro(codigo, body.descripcion());
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official != null) {
      exigirTipoPermitido(idExpediente, codigo);
      return caseDocs.actualizarTipo(official, idDocumento, codigo, descripcion);
    }
    DraftExpediente draft = requireDraft(idExpediente);
    if (draft.locked()) {
      throw ApiException.conflict("Los documentos ya están en procesamiento y no se pueden modificar.");
    }
    StoredDoc doc = draft.documentos().get(idDocumento);
    if (doc == null) {
      throw ApiException.notFound("Documento no encontrado: " + idDocumento);
    }
    exigirTipoPermitido(idExpediente, codigo);
    StoredDoc updated = doc.withTipo(codigo, descripcion);
    draft.documentos().put(idDocumento, updated);
    draft.marcarManual(idDocumento);
    return new TipoActualizadoDTO(idDocumento, codigo, "CLASIFICADO");
  }

  /**
   * La minuta de tercero solo existe en productos con vendedor persona jurídica: fuera del
   * catálogo del producto se rechaza aunque el catálogo esté vacío. SOPORTE_INGRESOS va como
   * requisito opcional de productos con compraventa (V104); si no está en el catálogo, se rechaza.
   */
  private void exigirTipoPermitido(String idExpediente, String codigo) {
    // OTRO vale en todo producto (carga libre); su descripción se valida aparte.
    if (LegalDocument.TIPO_OTRO.equals(codigo)) {
      return;
    }
    if (LegalDocument.TIPO_MINUTA_TERCERO.equals(codigo)) {
      // Solo en productos que la piden (vendedor compañía): el catálogo completo no basta.
      exigirMinutaTerceroDelProducto(idExpediente);
      return;
    }
    Set<String> permitidos =
        tiposPermitidos(idExpediente).stream()
            .map(TipoPermitidoDTO::codigo)
            .collect(java.util.stream.Collectors.toSet());
    boolean libre = permitidos.isEmpty();
    if (!libre && !permitidos.contains(codigo)) {
      throw ApiException.badRequest("Tipo documental no permitido para este expediente.");
    }
  }

  private void exigirMinutaTerceroDelProducto(String idExpediente) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    String producto;
    String canton;
    if (official != null) {
      producto = official.productCode();
      canton = official.canton();
    } else {
      DraftExpediente draft = requireDraft(idExpediente);
      producto = draft.productCode();
      canton = draft.canton();
    }
    boolean admite =
        StringUtils.hasText(producto)
            && productos.detalle(producto, canton).requisitos().stream()
                .anyMatch(r -> LegalDocument.TIPO_MINUTA_TERCERO.equals(r.documentTypeCode()));
    if (!admite) {
      throw ApiException.badRequest("Tipo documental no permitido para este expediente.");
    }
  }

  /**
   * Id de documento → descripción de los documentos OTRO (expediente o borrador del tenant). La IA
   * los recibe con esa descripción como tipo. Vacío si el id no es del tenant.
   */
  public Map<String, String> descripcionesOtro(String idExpediente) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official != null) {
      return caseDocs.descripcionesOtro(official);
    }
    DraftExpediente draft = borradorONull(idExpediente);
    if (draft == null) {
      return Map.of();
    }
    Map<String, String> out = new LinkedHashMap<>();
    synchronized (draft.documentos()) {
      for (StoredDoc doc : draft.documentos().values()) {
        if (LegalDocument.TIPO_OTRO.equals(doc.codigoTipoDocumento())
            && StringUtils.hasText(doc.descripcion())) {
          out.put(doc.idDocumento(), doc.descripcion());
        }
      }
    }
    return out;
  }

  /** Lectura del contenido por el bufete: solo se auditan los documentos de soporte. */
  public void registrarVista(String idExpediente, StoredDoc doc) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official != null && LegalDocument.esSoloSoporte(doc.codigoTipoDocumento())) {
      caseDocs.registrarVista(official, doc.idDocumento());
    }
  }

  /** Parte de un PDF separado: se guarda como documento nuevo del expediente guardado. */
  public DocumentoCargadoDTO subirParte(String idExpediente, String nombre, byte[] bytes, String codigoTipo) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official == null) {
      throw ApiException.badRequest("Solo se pueden separar documentos de un expediente guardado.");
    }
    exigirTipoPermitido(idExpediente, codigoTipo.trim());
    AuthPrincipal auth = AuthContext.get();
    String mime = mimeDeExtension(extensionOf(nombre));
    return caseDocs.subir(official, nombre, mime, bytes, codigoTipo.trim(), null);
  }

  /** Archiva el original tras separarlo: no se borra, sale de listados y de OCR. */
  public void archivar(String idExpediente, String idDocumento) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official == null) {
      throw ApiException.badRequest("Solo se pueden archivar documentos de un expediente guardado.");
    }
    AuthPrincipal auth = AuthContext.get();
    caseDocs.archivar(official, idDocumento, auth == null ? null : auth.userId());
  }

  public void eliminar(String idExpediente, String idDocumento) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official != null) {
      caseDocs.eliminar(official, idDocumento);
      return;
    }
    DraftExpediente draft = requireDraft(idExpediente);
    if (draft.locked()) {
      throw ApiException.conflict("Los documentos ya están en procesamiento y no se pueden modificar.");
    }
    if (draft.documentos().remove(idDocumento) == null) {
      throw ApiException.notFound("Documento no encontrado: " + idDocumento);
    }
    draft.ocrResultados().remove(idDocumento);
    draft.clasificaciones().remove(idDocumento);
  }

  /** POST iniciar-procesamiento / procesar-ia: encola Azure→Gemini una sola vez. */
  public IniciarProcesamientoResponse iniciarProcesamiento(String idExpediente) {
    DraftExpediente draft = requireDraft(idExpediente);
    if (draft.locked()) {
      return procesamientoEncolado(idExpediente);
    }
    if (draft.documentos().isEmpty()) {
      throw ApiException.badRequest("Debes cargar al menos un documento.");
    }
    List<StoredDoc> sinTipo =
        draft.documentos().values().stream()
            .filter(d -> !StringUtils.hasText(d.codigoTipoDocumento()))
            .toList();
    if (!sinTipo.isEmpty()) {
      throw ApiException.badRequest("Clasifica todos los archivos antes de continuar.");
    }
    if (!draft.startProcessingIfIdle()) {
      return procesamientoEncolado(idExpediente);
    }

    List<PrevalidacionDocumentoDTO> iniciales =
        draft.documentos().values().stream()
            .map(
                d ->
                    new PrevalidacionDocumentoDTO(
                        d.idDocumento(),
                        d.nombreOriginal(),
                        d.codigoTipoDocumento(),
                        "EN_PROCESO",
                        null))
            .toList();
    draft.initPrevalidacion(iniciales);
    draft.clearOcrResultados();

    AuthPrincipal auth = AuthContext.get();
    UUID tenantId = auth != null ? auth.tenantId() : null;
    procesamientoDocumentalService.procesarExpedienteCompletoAsync(idExpediente, tenantId, auth);

    return procesamientoEncolado(idExpediente);
  }

  private static IniciarProcesamientoResponse procesamientoEncolado(String idExpediente) {
    return new IniciarProcesamientoResponse(
        idExpediente,
        "EN_PROCESAMIENTO_IA",
        3,
        "Documentos enviados a extractor OCR Azure");
  }

  public PrevalidacionDTO obtenerPrevalidacion(String idExpediente) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official != null) {
      return caseDocs.prevalidacion(official);
    }
    DraftExpediente draft = requireDraft(idExpediente);
    PrevalidacionState state = draft.prevalidacion();
    if (state == null) {
      List<PrevalidacionDocumentoDTO> docs =
          draft.documentos().values().stream()
              .map(
                  d ->
                      new PrevalidacionDocumentoDTO(
                          d.idDocumento(),
                          d.nombreOriginal(),
                          d.codigoTipoDocumento(),
                          "EN_PROCESO",
                          null))
              .toList();
      return new PrevalidacionDTO(idExpediente, "EN_PROCESO", 0, 0, docs.size(), docs);
    }
    return new PrevalidacionDTO(
        idExpediente,
        state.estado(),
        state.confianza(),
        state.legibles(),
        state.total(),
        List.copyOf(state.documentos().values()));
  }

  /**
   * OCR/Gemini en memoria del borrador (no DB). Solo docs del draft actual. Persistencia a DB al
   * crear expediente vía {@link #persistirOcrAlCrearExpediente}.
   */
  public List<DocumentoOcrResultadoDTO> listarOcrResultados(String idExpediente) {
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official != null) {
      return caseDocs.listarOcr(official);
    }
    DraftExpediente draft = requireDraft(idExpediente);
    return draft.documentos().keySet().stream()
        .map(idDoc -> draft.ocrResultados().get(idDoc))
        .filter(java.util.Objects::nonNull)
        .toList();
  }

  /** OCR durable en {@code documento_texto_ocr}. La caché de borrador queda como espejo. */
  @org.springframework.transaction.annotation.Transactional
  public void guardarResultadoOcr(String idExpediente, DocumentoOcrResultadoDTO resultado) {
    if (resultado == null || !org.springframework.util.StringUtils.hasText(idExpediente)) {
      return;
    }
    CaseDocumentoStore.CaseFileContext official = caseDocs.context(idExpediente);
    if (official != null) {
      caseDocs.guardarOcr(official, resultado);
      return;
    }
    guardarOcrEnMemoria(idExpediente, resultado);
    var principal = com.lexia.api.modules.auth.AuthContext.get();
    UUID tenant =
        principal != null && principal.tenantId() != null
            ? principal.tenantId()
            : com.lexia.api.modules.tenancy.TenantContext.getTenantId();
    if (tenant == null) {
      // Con RLS (V109) una fila sin tenant no se puede escribir ni leer.
      throw new IllegalStateException("Guardar OCR requiere tenant: " + idExpediente);
    }
    DocumentoTextoOcr row =
        ocrRepository
            .findByIdExpedienteAndIdDocumento(idExpediente, resultado.idDocumento())
            .orElseGet(DocumentoTextoOcr::new);
    row.setTenantId(tenant);
    row.setIdExpediente(idExpediente);
    row.setIdDocumento(resultado.idDocumento());
    row.setTipoDocumento(resultado.tipoDocumento());
    row.setTextoOcr(resultado.textoOcr());
    row.setAnalisisJson(resultado.analisisJson());
    row.setEstadoDoc(
        org.springframework.util.StringUtils.hasText(resultado.estado())
            ? resultado.estado()
            : "EN_PROCESO");
    row.setMotivo(resultado.motivo());
    row.setConfianza(resultado.confianza());
    ocrRepository.save(row);
  }

  /** Borra una fila de {@code app.documento_texto_ocr} (ej. el consolidado antes de reprocesar). */
  @org.springframework.transaction.annotation.Transactional
  public void borrarOcr(String idExpediente, String idDocumento) {
    ocrRepository.deleteByIdExpedienteAndIdDocumento(idExpediente, idDocumento);
  }

  /**
   * Borrador en memoria para escrituras internas (sin hidratar desde BD). {@code null} si el
   * contexto es de otro tenant; sin contexto (tarea interna) se acepta.
   */
  private DraftExpediente draftDelTenantONull(String idExpediente) {
    if (idExpediente == null) {
      return null;
    }
    DraftExpediente draft = drafts.get(idExpediente);
    if (draft == null) {
      return null;
    }
    AuthPrincipal auth = AuthContext.get();
    UUID tenantActual = auth == null ? null : auth.tenantId();
    if (tenantActual != null && draft.tenantId() != null && !draft.tenantId().equals(tenantActual)) {
      LOG.warn("Escritura en borrador {} rechazada: pertenece a otro tenant", idExpediente);
      return null;
    }
    return draft;
  }

  /** Guarda resultado OCR+Gemini solo en RAM del borrador. */
  public void guardarOcrEnMemoria(String idExpediente, DocumentoOcrResultadoDTO resultado) {
    DraftExpediente draft = draftDelTenantONull(idExpediente);
    if (draft == null || resultado == null) {
      return;
    }
    draft.ocrResultados().put(resultado.idDocumento(), resultado);
  }

  void actualizarDocPrevalidacion(
      String idExpediente, String idDocumento, String estado, String motivo, int confianza) {
    DraftExpediente draft = draftDelTenantONull(idExpediente);
    if (draft == null) {
      return;
    }
    draft.patchDocPrevalidacion(idDocumento, estado, motivo, confianza);
  }

  void completarPrevalidacion(
      String idExpediente,
      String estado,
      int confianza,
      int legibles,
      int total,
      List<PrevalidacionDocumentoDTO> documentos) {
    DraftExpediente draft = draftDelTenantONull(idExpediente);
    if (draft == null) {
      return;
    }
    draft.completePrevalidacion(estado, confianza, legibles, total, documentos);
  }

  void marcarPrevalidacionError(String idExpediente, String motivo) {
    DraftExpediente draft = draftDelTenantONull(idExpediente);
    if (draft == null) {
      return;
    }
    draft.failPrevalidacion(motivo);
  }

  /** Bytes guardados para OCR (orden de carga). */
  public List<StoredDoc> documentosParaProcesar(String idExpediente) {
    DraftExpediente draft = requireDraft(idExpediente);
    synchronized (draft.documentos()) {
      return new ArrayList<>(draft.documentos().values());
    }
  }

  private DraftExpediente requireDraft(String idExpediente) {
    if (!StringUtils.hasText(idExpediente)) {
      throw missingDraft(idExpediente);
    }
    String key = idExpediente.trim();
    AuthPrincipal auth = AuthContext.get();
    UUID tenantActual = auth == null ? null : auth.tenantId();
    // El mapa es de todo el nodo: el tenant se valida también al leer de memoria.
    DraftExpediente cached = drafts.get(key);
    if (cached != null && cached.tenantId() != null) {
      if (!cached.tenantId().equals(tenantActual)) {
        LOG.warn("Borrador {} rechazado: pertenece a otro tenant", key);
        throw missingDraft(key);
      }
      cached.tocar();
      return cached;
    }
    UUID id = parseUuid(key);
    if (id == null) {
      LOG.warn("Borrador rechazado: id no es UUID ({})", key);
      throw missingDraft(key);
    }
    if (tenantActual == null) {
      LOG.warn("Borrador {} rechazado: sesión sin tenant", id);
      throw missingDraft(key);
    }
    Optional<ExpedienteBorrador> row = borradores.find(id, tenantActual);
    if (row.isEmpty()) {
      LOG.warn("Borrador {} no existe en app.expediente_borrador", id);
      throw missingDraft(key);
    }
    if (cached != null) {
      // En memoria sin tenant registrado: se acaba de validar contra la BD.
      cached.asignarTenant(tenantActual);
      cached.tocar();
      return cached;
    }
    ExpedienteBorrador persisted = row.get();
    DraftExpediente hydrated =
        new DraftExpediente(
            persisted.getId().toString(),
            persisted.getIdActo(),
            persisted.getProductCode(),
            persisted.getCanton(),
            IngestionMode.from(persisted.getIngestionMode()));
    hydrated.asignarTenant(tenantActual);
    DraftExpediente raced = drafts.putIfAbsent(persisted.getId().toString(), hydrated);
    if (raced != null) {
      raced.asignarTenant(tenantActual);
      return raced;
    }
    return hydrated;
  }

  private static UUID parseUuid(String raw) {
    try {
      return UUID.fromString(raw);
    } catch (IllegalArgumentException e) {
      return null;
    }
  }

  private static ApiException missingDraft(String idExpediente) {
    return ApiException.notFound("Expediente borrador no encontrado: " + idExpediente);
  }

  private static byte[] readBytes(MultipartFile file, IngestionMode mode) {
    if (file == null || file.isEmpty()) {
      throw ApiException.badRequest("Archivo vacío.");
    }
    if (file.getSize() > MAX_BYTES) {
      throw ApiException.badRequest("El archivo supera el máximo de 25 MB.");
    }
    String ext = extensionOf(originalName(file));
    if (!ALLOWED_EXT.contains(ext)) {
      throw ApiException.badRequest("Formato no permitido. Usa PDF, JPG, PNG o TIFF.");
    }
    if (mode.isFisicoEscaneado() && !"pdf".equals(ext)) {
      throw ApiException.badRequest("En modo físico escaneado solo se admite un PDF.");
    }
    try {
      byte[] bytes = file.getBytes();
      exigirFirma(ext, bytes);
      return bytes;
    } catch (IOException e) {
      throw ApiException.badRequest("No se pudo leer el archivo.");
    }
  }

  private static String originalName(MultipartFile file) {
    return StringUtils.hasText(file.getOriginalFilename()) ? file.getOriginalFilename() : "archivo";
  }

  private static String extensionOf(String name) {
    int dot = name.lastIndexOf('.');
    if (dot < 0 || dot == name.length() - 1) {
      return "";
    }
    return name.substring(dot + 1).toLowerCase(Locale.ROOT);
  }

  /**
   * MIME según la extensión ya validada. Nunca el Content-Type del cliente: se guarda y luego se
   * sirve tal cual (un text/html inline ejecutaría script en el origen de Lexia).
   */
  static String mimeDeExtension(String ext) {
    return switch (ext == null ? "" : ext) {
      case "pdf" -> "application/pdf";
      case "jpg", "jpeg" -> "image/jpeg";
      case "png" -> "image/png";
      case "tif", "tiff" -> "image/tiff";
      default -> "application/octet-stream";
    };
  }

  /** La firma (magic bytes) debe corresponder a la extensión: un .png con HTML dentro no pasa. */
  static void exigirFirma(String ext, byte[] bytes) {
    boolean valida =
        switch (ext == null ? "" : ext) {
          case "pdf" -> empiezaCon(bytes, '%', 'P', 'D', 'F');
          case "jpg", "jpeg" -> empiezaCon(bytes, 0xFF, 0xD8, 0xFF);
          case "png" -> empiezaCon(bytes, 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A);
          case "tif", "tiff" ->
              empiezaCon(bytes, 'I', 'I', 0x2A, 0x00) || empiezaCon(bytes, 'M', 'M', 0x00, 0x2A);
          default -> false;
        };
    if (!valida) {
      throw ApiException.badRequest(
          "pdf".equals(ext)
              ? "El archivo no es un PDF válido."
              : "El contenido del archivo no corresponde a su extensión.");
    }
  }

  private static boolean empiezaCon(byte[] bytes, int... firma) {
    if (bytes == null || bytes.length < firma.length) {
      return false;
    }
    for (int i = 0; i < firma.length; i++) {
      if ((bytes[i] & 0xFF) != firma[i]) {
        return false;
      }
    }
    return true;
  }

  private static String formatSize(long bytes) {
    if (bytes < 1024) {
      return bytes + " B";
    }
    double kb = bytes / 1024.0;
    if (kb < 1024) {
      return (kb < 10 ? String.format(Locale.ROOT, "%.1f", kb) : String.valueOf(Math.round(kb)))
          + " KB";
    }
    double mb = kb / 1024.0;
    return (mb < 10 ? String.format(Locale.ROOT, "%.1f", mb) : String.valueOf(Math.round(mb)))
        + " MB";
  }

  static final class DraftExpediente {
    private final String id;
    private final String idActo;
    private final String productCode;
    private final String canton;
    private final IngestionMode ingestionMode;
    private final Map<String, StoredDoc> documentos =
        Collections.synchronizedMap(new LinkedHashMap<>());
    /** OCR+LLM solo en RAM hasta crear expediente. */
    private final Map<String, DocumentoOcrResultadoDTO> ocrResultados = new ConcurrentHashMap<>();
    /** Clasificación por documento (automática o manual) hasta la promoción. */
    private final Map<String, ClasificacionBorrador> clasificaciones = new ConcurrentHashMap<>();
    /** Documento → compareciente hasta la promoción (luego va en app.document). */
    private final Map<String, UUID> comparecientes = new ConcurrentHashMap<>();
    private volatile boolean locked;
    private volatile PrevalidacionState prevalidacion;
    private volatile long ultimoUsoMs = System.currentTimeMillis();
    private volatile UUID tenantId;

    UUID tenantId() {
      return tenantId;
    }

    /** Solo la primera vez: un borrador no cambia de tenant. */
    synchronized void asignarTenant(UUID tenant) {
      if (tenantId == null) {
        tenantId = tenant;
      }
    }

    void tocar() {
      ultimoUsoMs = System.currentTimeMillis();
    }

    long ultimoUsoMs() {
      return ultimoUsoMs;
    }

    DraftExpediente(String id, String idActo) {
      this(id, idActo, null, null, IngestionMode.DIGITAL_SEPARADO);
    }

    DraftExpediente(
        String id,
        String idActo,
        String productCode,
        String canton,
        IngestionMode ingestionMode) {
      this.id = id;
      this.idActo = idActo;
      this.productCode = productCode;
      this.canton = canton;
      this.ingestionMode = ingestionMode == null ? IngestionMode.DIGITAL_SEPARADO : ingestionMode;
    }

    IngestionMode ingestionMode() {
      return ingestionMode;
    }

    String id() {
      return id;
    }

    String idActo() {
      return idActo;
    }

    String productCode() {
      return productCode;
    }

    String canton() {
      return canton;
    }

    Map<String, StoredDoc> documentos() {
      return documentos;
    }

    Map<String, DocumentoOcrResultadoDTO> ocrResultados() {
      return ocrResultados;
    }

    Map<String, UUID> comparecientes() {
      return comparecientes;
    }

    Map<String, ClasificacionBorrador> clasificaciones() {
      return clasificaciones;
    }

    /** El usuario eligió el tipo: MANUAL, conservando la última sugerencia del clasificador. */
    void marcarManual(String fileId) {
      clasificaciones.compute(
          fileId,
          (id, previa) ->
              new ClasificacionBorrador(
                  previa == null ? null : previa.tipoSugerido(),
                  previa == null ? null : previa.confianza(),
                  LegalDocument.ORIGEN_MANUAL,
                  LegalDocument.ESTADO_CLASIFICADO,
                  previa == null ? null : previa.modelo(),
                  Instant.now()));
    }

    /** Heurística (ingesta): no bloquea reclasificación por IA. */
    void marcarHeuristica(String fileId) {
      clasificaciones.compute(
          fileId,
          (id, previa) ->
              new ClasificacionBorrador(
                  previa == null ? null : previa.tipoSugerido(),
                  previa == null ? null : previa.confianza(),
                  LegalDocument.ORIGEN_HEURISTICA,
                  LegalDocument.ESTADO_PENDIENTE,
                  previa == null ? null : previa.modelo(),
                  Instant.now()));
    }

    /** Igual que en {@code LegalDocument}: MANUAL, o un tipo puesto sin pasar por el clasificador. */
    boolean tipoFijadoPorUsuario(StoredDoc doc) {
      ClasificacionBorrador c = clasificaciones.get(doc.idDocumento());
      if (c != null) {
        if (LegalDocument.ORIGEN_HEURISTICA.equals(c.origen())) {
          return false;
        }
        return LegalDocument.ORIGEN_MANUAL.equals(c.origen())
            || (c.origen() == null && StringUtils.hasText(doc.codigoTipoDocumento()));
      }
      return StringUtils.hasText(doc.codigoTipoDocumento());
    }

    void clearOcrResultados() {
      ocrResultados.clear();
    }

    synchronized boolean locked() {
      return locked;
    }

    /** Primer inicio gana. Un segundo iniciar-procesamiento no relanza el job. */
    synchronized boolean startProcessingIfIdle() {
      if (locked) {
        return false;
      }
      locked = true;
      return true;
    }

    PrevalidacionState prevalidacion() {
      return prevalidacion;
    }

    void initPrevalidacion(List<PrevalidacionDocumentoDTO> docs) {
      Map<String, PrevalidacionDocumentoDTO> map = new ConcurrentHashMap<>();
      for (PrevalidacionDocumentoDTO d : docs) {
        map.put(d.idDocumento(), d);
      }
      this.prevalidacion = new PrevalidacionState("EN_PROCESO", 0, 0, docs.size(), map);
    }

    synchronized void patchDocPrevalidacion(
        String idDocumento, String estado, String motivo, int confianza) {
      PrevalidacionState current = this.prevalidacion;
      if (current == null) {
        return;
      }
      PrevalidacionDocumentoDTO prev = current.documentos().get(idDocumento);
      if (prev == null) {
        return;
      }
      current
          .documentos()
          .put(
              idDocumento,
              new PrevalidacionDocumentoDTO(
                  prev.idDocumento(),
                  prev.nombreOriginal(),
                  prev.tipoDocumento(),
                  estado,
                  motivo));
      int legibles =
          (int)
              current.documentos().values().stream()
                  .filter(d -> "LEGIBLE".equals(d.estado()))
                  .count();
      this.prevalidacion =
          new PrevalidacionState(
              "EN_PROCESO",
              confianza,
              legibles,
              current.total(),
              current.documentos());
    }

    synchronized void completePrevalidacion(
        String estado,
        int confianza,
        int legibles,
        int total,
        List<PrevalidacionDocumentoDTO> documentos) {
      Map<String, PrevalidacionDocumentoDTO> map = new ConcurrentHashMap<>();
      for (PrevalidacionDocumentoDTO d : documentos) {
        map.put(d.idDocumento(), d);
      }
      this.prevalidacion = new PrevalidacionState(estado, confianza, legibles, total, map);
    }

    synchronized void failPrevalidacion(String motivo) {
      PrevalidacionState current = this.prevalidacion;
      Map<String, PrevalidacionDocumentoDTO> map = new ConcurrentHashMap<>();
      if (current != null) {
        for (PrevalidacionDocumentoDTO d : current.documentos().values()) {
          map.put(
              d.idDocumento(),
              new PrevalidacionDocumentoDTO(
                  d.idDocumento(),
                  d.nombreOriginal(),
                  d.tipoDocumento(),
                  "ERROR",
                  motivo));
        }
        this.prevalidacion = new PrevalidacionState("ERROR", 0, 0, current.total(), map);
      } else {
        this.prevalidacion = new PrevalidacionState("ERROR", 0, 0, 0, map);
      }
    }
  }

  record PrevalidacionState(
      String estado,
      int confianza,
      int legibles,
      int total,
      Map<String, PrevalidacionDocumentoDTO> documentos) {}

  public record StoredDoc(
      String idDocumento,
      String nombreOriginal,
      long sizeBytes,
      String tamano,
      String mimeType,
      byte[] bytes,
      String codigoTipoDocumento,
      String descripcion) {

    /** {@code descripcion}: solo para OTRO (la escribe el usuario); pasa al documento al promover. */
    public StoredDoc(
        String idDocumento,
        String nombreOriginal,
        long sizeBytes,
        String tamano,
        String mimeType,
        byte[] bytes,
        String codigoTipoDocumento) {
      this(
          idDocumento, nombreOriginal, sizeBytes, tamano, mimeType, bytes, codigoTipoDocumento, null);
    }

    StoredDoc withTipo(String codigo) {
      return withTipo(codigo, LegalDocument.TIPO_OTRO.equals(codigo) ? descripcion : null);
    }

    StoredDoc withTipo(String codigo, String descripcionOtro) {
      return new StoredDoc(
          idDocumento,
          nombreOriginal,
          sizeBytes,
          tamano,
          mimeType,
          bytes,
          codigo,
          LegalDocument.TIPO_OTRO.equals(codigo) ? descripcionOtro : null);
    }

    DocumentoCargadoDTO toDto() {
      return toDto(null);
    }

    DocumentoCargadoDTO toDto(ClasificacionBorrador clasificacion) {
      return new DocumentoCargadoDTO(
          idDocumento,
          nombreOriginal,
          tamano,
          codigoTipoDocumento,
          clasificacion == null ? null : clasificacion.tipoSugerido(),
          clasificacion == null ? null : clasificacion.estado(),
          clasificacion == null ? null : clasificacion.origen(),
          null,
          null,
          null,
          descripcion);
    }
  }

  /**
   * Reemplazo validado sin persistir.
   *
   * @param tipoCliente tipo elegido por el usuario y resuelto al catálogo (null si no eligió).
   * @param tipoActual tipo del documento antes del reemplazo.
   * @param tipoFinal tipo que tendrá el documento si se guarda.
   * @param expediente true si es un expediente persistido (versionado), false si es un borrador.
   */
  public record ReemplazoPreparado(
      String sessionId,
      String fileId,
      String nombre,
      String mime,
      byte[] bytes,
      String tamano,
      String tipoCliente,
      String tipoActual,
      String tipoFinal,
      boolean escaneado,
      boolean expediente) {

    /** El archivo nuevo como documento, para el OCR previo y para el borrador. */
    public StoredDoc candidato() {
      return new StoredDoc(fileId, nombre, bytes.length, tamano, mime, bytes, tipoFinal);
    }
  }

  /**
   * Clasificación de un documento del borrador; viaja al {@code LegalDocument} en la promoción.
   * {@code origen} null = el clasificador solo sugirió (no asignó).
   */
  public record ClasificacionBorrador(
      String tipoSugerido,
      BigDecimal confianza,
      String origen,
      String estado,
      String modelo,
      Instant clasificadoEn) {}
}
