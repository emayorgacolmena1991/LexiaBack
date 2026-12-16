package com.lexia.api.modules.expedientes.requisitos;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.modules.expedientes.documentos.CaseDocumentoStore;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorrador;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorradorStore;
import com.lexia.api.modules.expedientes.documentos.LegalDocument;
import com.lexia.api.modules.expedientes.documentos.LegalDocumentRepository;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.ValidacionesExpedienteDTO;
import com.lexia.api.modules.expedientes.escrituracion.core.EscrituracionDtos.VigenciaDocumentoDTO;
import com.lexia.api.modules.expedientes.escrituracion.core.ProcesarExpedienteCompletoResult;
import com.lexia.api.modules.expedientes.reglas.ProductoBiessService;
import com.lexia.api.modules.expedientes.requisitos.VigenciaDocumentoService.ResultadoVigencia;
import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore.DocumentoExtraidoDTO;
import com.lexia.api.modules.auth.AuthContext;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Calcula y expone las validaciones del expediente: vigencia de documentos. No condicional: usa
 * ObjectProvider para VigenciaDocumentoService que sí lo es.
 */
@Service
public class ValidacionesExpedienteService {

  private static final Logger LOG = LoggerFactory.getLogger(ValidacionesExpedienteService.class);

  private final CaseDocumentoStore caseDocs;
  private final LegalDocumentRepository documentRepo;
  private final ProductoBiessService productos;
  private final ObjectProvider<VigenciaDocumentoService> vigenciaProvider;
  private final ExpedienteBorradorStore borradores;
  private final ObjectMapper objectMapper;

  public ValidacionesExpedienteService(
      CaseDocumentoStore caseDocs,
      LegalDocumentRepository documentRepo,
      ProductoBiessService productos,
      ObjectProvider<VigenciaDocumentoService> vigenciaProvider,
      ExpedienteBorradorStore borradores,
      ObjectMapper objectMapper) {
    this.caseDocs = caseDocs;
    this.documentRepo = documentRepo;
    this.productos = productos;
    this.vigenciaProvider = vigenciaProvider;
    this.borradores = borradores;
    this.objectMapper = objectMapper;
  }

  @Transactional(readOnly = true)
  public ValidacionesExpedienteDTO validaciones(String idExpediente) {
    VigenciaDocumentoService svc = vigenciaProvider.getIfAvailable();
    if (svc == null) {
      return new ValidacionesExpedienteDTO(List.of());
    }
    CaseDocumentoStore.CaseFileContext ctx = caseDocs.context(idExpediente);
    if (ctx == null) {
      return validacionesBorrador(svc, idExpediente);
    }
    List<LegalDocument> docs =
        documentRepo.findByCaseIdAndTenantIdAndDeletedAtIsNullOrderByCreatedAtAsc(
            ctx.caseId(), ctx.tenantId());
    List<RequisitosService.RequisitoAplicable> requisitos =
        productos
            .resolverRequisitos(ctx.tenantId(), ctx.caseId(), ctx.productCode(), ctx.canton())
            .requisitos();
    return aDto(svc.calcular(ctx.tenantId(), ctx.caseId(), docs, requisitos));
  }

  /** Borrador del wizard: vigencias desde el último estudio IA; sin expediente persistido. */
  private ValidacionesExpedienteDTO validacionesBorrador(VigenciaDocumentoService svc, String id) {
    UUID borradorId;
    try {
      borradorId = UUID.fromString(id);
    } catch (IllegalArgumentException e) {
      return new ValidacionesExpedienteDTO(List.of());
    }
    UUID tenantId = AuthContext.require().tenantId();
    ExpedienteBorrador borrador = borradores.find(borradorId, tenantId).orElse(null);
    if (borrador == null) {
      return new ValidacionesExpedienteDTO(List.of());
    }
    List<RequisitosService.RequisitoAplicable> requisitos =
        productos
            .resolverRequisitos(tenantId, null, borrador.getProductCode(), borrador.getCanton())
            .requisitos();
    return aDto(svc.calcularDesdeEstudio(tenantId, documentosDeBorrador(borrador), requisitos));
  }

  private List<DocumentoExtraidoDTO> documentosDeBorrador(ExpedienteBorrador borrador) {
    if (!StringUtils.hasText(borrador.getDatosExtraidos())) {
      return List.of();
    }
    try {
      ProcesarExpedienteCompletoResult previo =
          objectMapper.readValue(borrador.getDatosExtraidos(), ProcesarExpedienteCompletoResult.class);
      return previo.documentosExtraidos() == null ? List.of() : previo.documentosExtraidos();
    } catch (JsonProcessingException e) {
      LOG.warn("validaciones borrador id={}: datos_extraidos ilegible", borrador.getId());
      return List.of();
    }
  }

  private static ValidacionesExpedienteDTO aDto(List<ResultadoVigencia> resultados) {
    List<VigenciaDocumentoDTO> dtos =
        resultados.stream()
            .map(
                r ->
                    new VigenciaDocumentoDTO(
                        r.documentId() != null ? r.documentId().toString() : null,
                        r.docType(),
                        r.docNombre(),
                        r.estado().name(),
                        r.mensaje(),
                        r.fechaEfectiva()))
            .toList();
    return new ValidacionesExpedienteDTO(dtos);
  }
}
