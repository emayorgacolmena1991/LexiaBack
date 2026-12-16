package com.lexia.api.modules.expedientes.documentos;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.caso.LegalCase;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.DocumentoCargadoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.DocumentoOcrResultadoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.PrevalidacionDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.PrevalidacionDocumentoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.TipoActualizadoDTO;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoService.StoredDoc;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFile;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFileRepository;
import com.lexia.api.modules.expedientes.caso.ExpedienteSeguimientoService;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Documentos del expediente oficial ({@code legal_case}). Reemplaza el mapa en memoria del
 * borrador una vez promovido.
 */
@Service
public class CaseDocumentoStore {

  private final LegalCaseRepository legalCases;
  private final WritingFileRepository writingFiles;
  private final LegalDocumentRepository documents;
  private final DocumentVersionRepository versions;
  private final DocumentoTextoOcrRepository ocrRows;
  private final ExpedienteDocumentoStorage storage;
  private final ObjectProvider<ExpedienteSeguimientoService> seguimiento;
  private final ObjectProvider<DocumentClasificacionMemoriaService> memoriaClasificacion;

  public CaseDocumentoStore(
      LegalCaseRepository legalCases,
      WritingFileRepository writingFiles,
      LegalDocumentRepository documents,
      DocumentVersionRepository versions,
      DocumentoTextoOcrRepository ocrRows,
      ExpedienteDocumentoStorage storage,
      ObjectProvider<ExpedienteSeguimientoService> seguimiento,
      ObjectProvider<DocumentClasificacionMemoriaService> memoriaClasificacion) {
    this.legalCases = legalCases;
    this.writingFiles = writingFiles;
    this.documents = documents;
    this.versions = versions;
    this.ocrRows = ocrRows;
    this.storage = storage;
    this.seguimiento = seguimiento;
    this.memoriaClasificacion = memoriaClasificacion;
  }

  public CaseFileContext context(String rawId) {
    UUID id = parse(rawId);
    AuthPrincipal auth = AuthContext.get();
    if (id == null || auth == null || auth.tenantId() == null) {
      return null;
    }
    LegalCase legalCase =
        legalCases.findByIdAndTenantIdAndDeletedAtIsNull(id, auth.tenantId()).orElse(null);
    if (legalCase == null) {
      return null;
    }
    WritingFile writing =
        writingFiles
            .findByCaseIdAndTenantIdAndDeletedAtIsNull(legalCase.getId(), auth.tenantId())
            .orElse(null);
    String product =
        writing != null && StringUtils.hasText(writing.getProductCode())
            ? writing.getProductCode()
            : legalCase.getProductCode();
    String canton = writing == null ? null : writing.getCanton();
    String modeName =
        writing != null && StringUtils.hasText(writing.getIngestionMode())
            ? writing.getIngestionMode()
            : legalCase.getIngestionMode();
    return new CaseFileContext(
        legalCase.getId(), auth.tenantId(), product, canton, IngestionMode.from(modeName));
  }

  public boolean isCase(String rawId) {
    return context(rawId) != null;
  }

  /** Contexto para jobs sin sesión HTTP (p. ej. ticket municipal automático). */
  @Transactional(readOnly = true)
  public java.util.Optional<CaseFileContext> contextSinSesion(UUID tenantId, UUID caseId) {
    if (tenantId == null || caseId == null) {
      return java.util.Optional.empty();
    }
    LegalCase legalCase =
        legalCases.findByIdAndTenantIdAndDeletedAtIsNull(caseId, tenantId).orElse(null);
    if (legalCase == null) {
      return java.util.Optional.empty();
    }
    WritingFile writing =
        writingFiles
            .findByCaseIdAndTenantIdAndDeletedAtIsNull(legalCase.getId(), tenantId)
            .orElse(null);
    String product =
        writing != null && StringUtils.hasText(writing.getProductCode())
            ? writing.getProductCode()
            : legalCase.getProductCode();
    String canton = writing == null ? null : writing.getCanton();
    String modeName =
        writing != null && StringUtils.hasText(writing.getIngestionMode())
            ? writing.getIngestionMode()
            : legalCase.getIngestionMode();
    return java.util.Optional.of(
        new CaseFileContext(
            legalCase.getId(), tenantId, product, canton, IngestionMode.from(modeName)));
  }

  /**
   * Adjunta un PDF al expediente bufete desde un proceso automático (sin AuthContext). Devuelve el
   * id del documento creado.
   */
  @Transactional
  public UUID adjuntarIntegracion(
      UUID tenantId,
      UUID caseId,
      UUID uploadedByUserId,
      String original,
      String mime,
      byte[] bytes,
      String observacion) {
    CaseFileContext ctx =
        contextSinSesion(tenantId, caseId)
            .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));
    LegalDocument doc = LegalDocument.create(ctx.tenantId(), ctx.caseId(), original, null);
    doc.classify(LegalDocument.TIPO_OTRO);
    doc.describirOtro("Orden de pago municipal");
    doc.registrarCarga(
        uploadedByUserId,
        StringUtils.hasText(observacion) ? observacion.trim() : "Ticket portal municipal");
    ExpedienteDocumentoStorage.Stored stored =
        storage.guardarVersion(
            ctx.tenantId(), ctx.caseId(), doc.getId(), 1, original, mime, bytes);
    storage.borrarSiHayRollback(stored.clave());
    documents.save(doc);
    versions.save(
        DocumentVersion.upload(
            ctx.tenantId(), doc.getId(), 1, mime, stored.sha256(), stored.clave()));
    seguimiento.ifAvailable(
        service -> service.documentoSubido(ctx.caseId(), ctx.tenantId(), original));
    return doc.getId();
  }

  @Transactional(readOnly = true)
  public List<DocumentoCargadoDTO> listar(CaseFileContext ctx) {
    List<DocumentoCargadoDTO> rows = new ArrayList<>();
    ExpedienteSeguimientoService nombres = seguimiento.getIfAvailable();
    Map<UUID, String> autores = new java.util.HashMap<>();
    for (LegalDocument doc :
        documents.findByCaseIdAndTenantIdAndDeletedAtIsNullOrderByCreatedAtAsc(
            ctx.caseId(), ctx.tenantId())) {
      DocumentVersion version = latest(doc.getId(), ctx.tenantId());
      long bytes = version == null ? 0 : storage.size(version.getStorageKey());
      String autor =
          doc.getUploadedBy() == null || nombres == null
              ? null
              : autores.computeIfAbsent(doc.getUploadedBy(), nombres::actor);
      rows.add(
          new DocumentoCargadoDTO(
              doc.getId().toString(),
              doc.getName(),
              formatSize(bytes),
              doc.getDocType(),
              doc.getTipoSugerido(),
              doc.getClasificacionEstado(),
              doc.getClasificacionOrigen(),
              autor,
              doc.getCreatedAt(),
              doc.getObservacion(),
              LegalDocument.TIPO_OTRO.equals(doc.getDocType()) ? doc.getDescripcionTipo() : null,
              doc.getComparecienteId() == null ? null : doc.getComparecienteId().toString()));
    }
    return rows;
  }

  /** Id de documento → descripción, solo de los documentos OTRO del expediente (para la IA). */
  @Transactional(readOnly = true)
  public Map<String, String> descripcionesOtro(CaseFileContext ctx) {
    Map<String, String> out = new java.util.LinkedHashMap<>();
    for (LegalDocument doc :
        documents.findByCaseIdAndTenantIdAndDeletedAtIsNullOrderByCreatedAtAsc(
            ctx.caseId(), ctx.tenantId())) {
      if (LegalDocument.TIPO_OTRO.equals(doc.getDocType())
          && StringUtils.hasText(doc.getDescripcionTipo())) {
        out.put(doc.getId().toString(), doc.getDescripcionTipo());
      }
    }
    return out;
  }

  @Transactional
  public DocumentoCargadoDTO subir(CaseFileContext ctx, String original, String mime, byte[] bytes) {
    return subir(ctx, original, mime, bytes, null, null);
  }

  /** {@code tipoElegido}: casilla de la UI, ya validado contra los tipos del producto; queda MANUAL. */
  @Transactional
  public DocumentoCargadoDTO subir(
      CaseFileContext ctx,
      String original,
      String mime,
      byte[] bytes,
      String tipoElegido,
      String observacion) {
    String tipo =
        ctx.ingestionMode().isFisicoEscaneado() ? IngestionMode.EXPEDIENTE_FISICO_ESCANEADO : null;
    // Físico = un solo PDF: si ya hay, reemplaza (regularización / re-carga).
    if (ctx.ingestionMode().isFisicoEscaneado()) {
      List<LegalDocument> existentes =
          documents.findByCaseIdAndTenantIdAndDeletedAtIsNullOrderByCreatedAtAsc(
              ctx.caseId(), ctx.tenantId());
      if (!existentes.isEmpty()) {
        return reemplazar(
                ctx, existentes.get(0).getId().toString(), original, mime, bytes, tipo)
            .toDto();
      }
    }
    LegalDocument doc = LegalDocument.create(ctx.tenantId(), ctx.caseId(), original, tipo);
    if (tipo == null && StringUtils.hasText(tipoElegido)) {
      doc.classify(tipoElegido.trim());
    }
    AuthPrincipal auth = AuthContext.get();
    doc.registrarCarga(
        auth == null ? null : auth.userId(),
        StringUtils.hasText(observacion) ? observacion.trim() : null);
    ExpedienteDocumentoStorage.Stored stored =
        storage.guardarVersion(ctx.tenantId(), ctx.caseId(), doc.getId(), 1, original, mime, bytes);
    storage.borrarSiHayRollback(stored.clave());
    documents.save(doc);
    versions.save(
        DocumentVersion.upload(
            ctx.tenantId(), doc.getId(), 1, mime, stored.sha256(), stored.clave()));
    seguimiento.ifAvailable(
        service -> service.documentoSubido(ctx.caseId(), ctx.tenantId(), original));
    return new DocumentoCargadoDTO(
        doc.getId().toString(), original, formatSize(bytes.length), doc.getDocType());
  }

  /** Liga el documento a un compareciente (null desliga). El compareciente ya se validó. */
  @Transactional
  public void ligarCompareciente(CaseFileContext ctx, String idDocumento, UUID comparecienteId) {
    LegalDocument doc = requireDoc(ctx, idDocumento);
    doc.ligarCompareciente(comparecienteId);
    documents.save(doc);
  }

  /** Id de documento → compareciente, solo de los documentos ligados. */
  @Transactional(readOnly = true)
  public Map<String, UUID> comparecientesPorDocumento(CaseFileContext ctx) {
    Map<String, UUID> out = new java.util.LinkedHashMap<>();
    for (LegalDocument doc :
        documents.findByCaseIdAndTenantIdAndDeletedAtIsNullOrderByCreatedAtAsc(
            ctx.caseId(), ctx.tenantId())) {
      if (doc.getComparecienteId() != null) {
        out.put(doc.getId().toString(), doc.getComparecienteId());
      }
    }
    return out;
  }

  /** Promoción del borrador: copia la descripción de un documento OTRO. */
  @Transactional
  public void describirOtro(CaseFileContext ctx, String idDocumento, String descripcion) {
    if (!StringUtils.hasText(descripcion)) {
      return;
    }
    LegalDocument doc = requireDoc(ctx, idDocumento);
    doc.describirOtro(descripcion);
    documents.save(doc);
  }

  /** Auditoría de lectura del bufete; la de la notaría vive en la remisión. */
  public void registrarVista(CaseFileContext ctx, String idDocumento) {
    seguimiento.ifAvailable(
        service -> service.documentoVisto(ctx.caseId(), ctx.tenantId(), UUID.fromString(idDocumento)));
  }

  @Transactional
  public TipoActualizadoDTO actualizarTipo(CaseFileContext ctx, String idDocumento, String codigo) {
    return actualizarTipo(ctx, idDocumento, codigo, null);
  }

  /** {@code descripcionOtro}: ya validada; solo se guarda si el tipo es OTRO. */
  @Transactional
  public TipoActualizadoDTO actualizarTipo(
      CaseFileContext ctx, String idDocumento, String codigo, String descripcionOtro) {
    LegalDocument doc = requireDoc(ctx, idDocumento);
    if (ctx.ingestionMode().isFisicoEscaneado()) {
      doc.classify(IngestionMode.EXPEDIENTE_FISICO_ESCANEADO);
    } else {
      doc.classify(codigo, descripcionOtro);
    }
    documents.save(doc);
    tipoEnFilaOcr(ctx, doc);
    registrarMemoriaManual(ctx, doc);
    return new TipoActualizadoDTO(doc.getId().toString(), doc.getDocType(), "CLASIFICADO");
  }

  @Transactional
  public boolean prepararReclasificacion(CaseFileContext ctx, String idDocumento) {
    LegalDocument doc = requireDoc(ctx, idDocumento);
    if (LegalDocument.ORIGEN_MANUAL.equals(doc.getClasificacionOrigen())) {
      return false;
    }
    doc.prepararParaReclasificacion();
    documents.save(doc);
    return true;
  }

  @Transactional
  public TipoActualizadoDTO asignarTipoHeuristico(CaseFileContext ctx, String idDocumento, String codigo) {
    LegalDocument doc = requireDoc(ctx, idDocumento);
    if (ctx.ingestionMode().isFisicoEscaneado()) {
      doc.classify(IngestionMode.EXPEDIENTE_FISICO_ESCANEADO);
    } else {
      doc.asignarTipoHeuristico(codigo);
    }
    documents.save(doc);
    tipoEnFilaOcr(ctx, doc);
    return new TipoActualizadoDTO(doc.getId().toString(), doc.getDocType(), "PENDIENTE");
  }

  /** El {@code <documento tipo>} que recibe la IA sale de la fila OCR: va con el tipo vigente. */
  private void tipoEnFilaOcr(CaseFileContext ctx, LegalDocument doc) {
    ocrRows
        .findByIdExpedienteAndIdDocumento(ctx.caseId().toString(), doc.getId().toString())
        .filter(row -> !java.util.Objects.equals(row.getTipoDocumento(), doc.getDocType()))
        .ifPresent(
            row -> {
              row.setTipoDocumento(doc.getDocType());
              ocrRows.save(row);
            });
  }

  /** Estado de clasificación antes de llamar al LLM (fuera de la transacción de la llamada). */
  @Transactional(readOnly = true)
  public ClasificacionActual clasificacionActual(CaseFileContext ctx, String fileId) {
    LegalDocument doc = requireDoc(ctx, fileId);
    return new ClasificacionActual(doc.getDocType(), doc.tipoFijadoPorUsuario());
  }

  /**
   * Guarda el resultado del clasificador. Se relee el documento: si entre la llamada al LLM y
   * ahora alguien lo clasificó a mano, {@code asignar} no tiene efecto.
   *
   * @return el tipo vigente del documento tras aplicar.
   */
  @Transactional
  public String aplicarClasificacion(
      CaseFileContext ctx,
      String fileId,
      String tipo,
      java.math.BigDecimal confianza,
      String modelo,
      String estado,
      boolean asignar) {
    LegalDocument doc = requireDoc(ctx, fileId);
    doc.registrarClasificacionAuto(tipo, confianza, modelo, estado, asignar);
    documents.save(doc);
    if (asignar && LegalDocument.ORIGEN_AUTO.equals(doc.getClasificacionOrigen())) {
      registrarMemoriaAuto(ctx, doc, null);
    }
    return doc.getDocType();
  }

  private void registrarMemoriaManual(CaseFileContext ctx, LegalDocument doc) {
    DocumentClasificacionMemoriaService memoria = memoriaClasificacion.getIfAvailable();
    if (memoria == null) {
      return;
    }
    String excerpt =
        ocrRows
            .findByIdExpedienteAndIdDocumento(ctx.caseId().toString(), doc.getId().toString())
            .map(row -> row.getTextoOcr())
            .orElse(null);
    memoria.registrar(
        ctx.tenantId(), doc.getId(), doc.getDocType(), LegalDocument.ORIGEN_MANUAL, excerpt);
  }

  public void registrarMemoriaAuto(CaseFileContext ctx, LegalDocument doc, String textoOcr) {
    DocumentClasificacionMemoriaService memoria = memoriaClasificacion.getIfAvailable();
    if (memoria == null) {
      return;
    }
    String excerpt = textoOcr;
    if (!StringUtils.hasText(excerpt)) {
      excerpt =
          ocrRows
              .findByIdExpedienteAndIdDocumento(ctx.caseId().toString(), doc.getId().toString())
              .map(row -> row.getTextoOcr())
              .orElse(null);
    }
    memoria.registrar(
        ctx.tenantId(), doc.getId(), doc.getDocType(), LegalDocument.ORIGEN_AUTO, excerpt);
  }

  @Transactional
  public void registrarErrorClasificacion(CaseFileContext ctx, String fileId, String modelo) {
    LegalDocument doc = requireDoc(ctx, fileId);
    doc.registrarErrorClasificacion(modelo);
    documents.save(doc);
  }

  /**
   * Promoción: el documento recién creado hereda tipo y clasificación del borrador tal cual (sin
   * reclasificar). En escaneado el tipo es fijo y va por {@link #actualizarTipo}.
   */
  @Transactional
  public void copiarClasificacion(
      CaseFileContext ctx,
      String fileId,
      String docType,
      CargaDocumentoService.ClasificacionBorrador clasificacion) {
    LegalDocument doc = requireDoc(ctx, fileId);
    doc.copiarClasificacion(
        docType,
        clasificacion.tipoSugerido(),
        clasificacion.confianza(),
        clasificacion.origen(),
        clasificacion.estado(),
        clasificacion.modelo(),
        clasificacion.clasificadoEn());
    documents.save(doc);
  }

  @Transactional
  public void eliminar(CaseFileContext ctx, String idDocumento) {
    LegalDocument doc = requireDoc(ctx, idDocumento);
    doc.softDelete();
    documents.save(doc);
    ocrRows
        .findByIdExpedienteAndIdDocumento(ctx.caseId().toString(), doc.getId().toString())
        .ifPresent(ocrRows::delete);
    seguimiento.ifAvailable(
        service ->
            service.documentoEliminado(ctx.caseId(), ctx.tenantId(), doc.getId(), doc.getName()));
  }

  @Transactional(readOnly = true)
  public StoredDoc requireStoredDoc(CaseFileContext ctx, String fileId) {
    LegalDocument doc = requireDoc(ctx, fileId);
    DocumentVersion version = latest(doc.getId(), ctx.tenantId());
    if (version == null) {
      throw ApiException.notFound("Documento no encontrado: " + fileId);
    }
    byte[] bytes = storage.read(version.getStorageKey());
    return new StoredDoc(
        doc.getId().toString(),
        doc.getName(),
        bytes.length,
        formatSize(bytes.length),
        version.getMimeType(),
        bytes,
        doc.getDocType());
  }

  @Transactional(readOnly = true)
  public Integer versionActual(CaseFileContext ctx, String fileId) {
    DocumentVersion version = latest(requireDoc(ctx, fileId).getId(), ctx.tenantId());
    return version == null ? null : version.getVersionNo();
  }

  @Transactional
  public StoredDoc reemplazar(
      CaseFileContext ctx, String fileId, String original, String mime, byte[] bytes, String tipo) {
    LegalDocument doc = requireDoc(ctx, fileId);
    String tipoPrevio = doc.getDocType();
    String tipoFinal =
        ctx.ingestionMode().isFisicoEscaneado()
            ? IngestionMode.EXPEDIENTE_FISICO_ESCANEADO
            : (StringUtils.hasText(tipo) ? tipo.trim() : tipoPrevio);
    doc.rename(original, tipoFinal);
    if (!java.util.Objects.equals(tipoPrevio, tipoFinal)) {
      // El usuario eligió otro tipo al reemplazar: es una clasificación manual.
      doc.classify(tipoFinal);
    }
    documents.save(doc);
    int next =
        versions
            .findFirstByDocumentIdAndTenantIdOrderByVersionNoDesc(doc.getId(), ctx.tenantId())
            .map(version -> version.getVersionNo() + 1)
            .orElse(1);
    // Clave nueva por versión: el archivo de la versión anterior queda intacto.
    ExpedienteDocumentoStorage.Stored stored =
        storage.guardarVersion(ctx.tenantId(), ctx.caseId(), doc.getId(), next, original, mime, bytes);
    // Si la transacción del reemplazo (versión, fila OCR, consolidado) se revierte, no queda archivo huérfano.
    storage.borrarSiHayRollback(stored.clave());
    versions.save(
        DocumentVersion.upload(
            ctx.tenantId(), doc.getId(), next, mime, stored.sha256(), stored.clave()));
    return new StoredDoc(
        doc.getId().toString(),
        doc.getName(),
        bytes.length,
        formatSize(bytes.length),
        mime,
        bytes,
        doc.getDocType());
  }

  @Transactional
  public void guardarOcr(CaseFileContext ctx, DocumentoOcrResultadoDTO resultado) {
    if (resultado == null || !StringUtils.hasText(resultado.idDocumento())) {
      return;
    }
    DocumentoTextoOcr row =
        ocrRows
            .findByIdExpedienteAndIdDocumento(ctx.caseId().toString(), resultado.idDocumento())
            .orElseGet(DocumentoTextoOcr::new);
    row.setTenantId(ctx.tenantId());
    row.setIdExpediente(ctx.caseId().toString());
    row.setIdDocumento(resultado.idDocumento());
    row.setTipoDocumento(resultado.tipoDocumento());
    row.setTextoOcr(resultado.textoOcr());
    row.setAnalisisJson(resultado.analisisJson());
    row.setEstadoDoc(
        StringUtils.hasText(resultado.estado()) ? resultado.estado() : "EN_PROCESO");
    row.setMotivo(resultado.motivo());
    row.setConfianza(resultado.confianza());
    ocrRows.save(row);
  }

  @Transactional(readOnly = true)
  public List<DocumentoOcrResultadoDTO> listarOcr(CaseFileContext ctx) {
    Map<String, String> names = new LinkedHashMap<>();
    for (LegalDocument doc :
        documents.findByCaseIdAndTenantIdAndDeletedAtIsNullOrderByCreatedAtAsc(
            ctx.caseId(), ctx.tenantId())) {
      names.put(doc.getId().toString(), doc.getName());
    }
    List<DocumentoOcrResultadoDTO> rows = new ArrayList<>();
    for (DocumentoTextoOcr row : ocrRows.findByIdExpedienteOrderByCreatedAtAsc(ctx.caseId().toString())) {
      if (!names.containsKey(row.getIdDocumento())) {
        continue;
      }
      rows.add(
          new DocumentoOcrResultadoDTO(
              row.getIdDocumento(),
              names.get(row.getIdDocumento()),
              row.getTipoDocumento(),
              row.getTextoOcr(),
              row.getAnalisisJson(),
              row.getEstadoDoc(),
              row.getMotivo(),
              row.getConfianza()));
    }
    return rows;
  }

  @Transactional(readOnly = true)
  public PrevalidacionDTO prevalidacion(CaseFileContext ctx) {
    List<DocumentoCargadoDTO> docs =
        listar(ctx).stream()
            .filter(d -> !LegalDocument.esSoloSoporte(d.codigoTipoDocumento()))
            .toList();
    Map<String, DocumentoOcrResultadoDTO> ocr = new LinkedHashMap<>();
    for (DocumentoOcrResultadoDTO row : listarOcr(ctx)) {
      ocr.put(row.idDocumento(), row);
    }
    List<PrevalidacionDocumentoDTO> items = new ArrayList<>();
    int legibles = 0;
    int confianzaSum = 0;
    int confianzaN = 0;
    boolean allDone = !docs.isEmpty();
    for (DocumentoCargadoDTO doc : docs) {
      DocumentoOcrResultadoDTO row = ocr.get(doc.idDocumento());
      String estado = "EN_PROCESO";
      String motivo = null;
      if (row != null) {
        estado = row.estado() == null ? "REVISAR" : row.estado();
        motivo = row.motivo();
        if ("LEGIBLE".equalsIgnoreCase(estado)) {
          legibles++;
        }
        if (row.confianza() != null) {
          confianzaSum += row.confianza();
          confianzaN++;
        }
      } else {
        allDone = false;
      }
      items.add(
          new PrevalidacionDocumentoDTO(
              doc.idDocumento(), doc.nombreOriginal(), doc.codigoTipoDocumento(), estado, motivo));
    }
    int confianza = confianzaN == 0 ? 0 : Math.round((float) confianzaSum / confianzaN);
    String estado = docs.isEmpty() ? "EN_PROCESO" : (allDone ? "COMPLETADA" : "EN_PROCESO");
    return new PrevalidacionDTO(
        ctx.caseId().toString(), estado, confianza, legibles, docs.size(), items);
  }

  private LegalDocument requireDoc(CaseFileContext ctx, String rawId) {
    UUID id = parse(rawId);
    if (id == null) {
      throw ApiException.notFound("Documento no encontrado: " + rawId);
    }
    LegalDocument doc =
        documents.findByIdAndTenantIdAndDeletedAtIsNull(id, ctx.tenantId()).orElse(null);
    if (doc == null || doc.getCaseId() == null || !doc.getCaseId().equals(ctx.caseId())) {
      throw ApiException.notFound("Documento no encontrado: " + rawId);
    }
    return doc;
  }

  private DocumentVersion latest(UUID documentId, UUID tenantId) {
    return versions
        .findFirstByDocumentIdAndTenantIdOrderByVersionNoDesc(documentId, tenantId)
        .orElse(null);
  }

  private static UUID parse(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    try {
      return UUID.fromString(raw.trim());
    } catch (IllegalArgumentException ex) {
      return null;
    }
  }

  static String formatSize(long bytes) {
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

  /** @param fijadoPorUsuario MANUAL o tipo previo a la clasificación automática. */
  public record ClasificacionActual(String docType, boolean fijadoPorUsuario) {}

  public record CaseFileContext(
      UUID caseId, UUID tenantId, String productCode, String canton, IngestionMode ingestionMode) {}
}
