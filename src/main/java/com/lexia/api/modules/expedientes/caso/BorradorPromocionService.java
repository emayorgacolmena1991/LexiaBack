package com.lexia.api.modules.expedientes.caso;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.CaseDetailItem;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.CreateCaseRequest;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.PromoverBorradorRequest;
import com.lexia.api.modules.expedientes.comparecientes.Compareciente;
import com.lexia.api.modules.expedientes.comparecientes.ComparecientesService;
import com.lexia.api.modules.expedientes.comparecientes.RolCompareciente;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorrador;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorradorStore;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

/**
 * Convierte {@code expediente_borrador} en {@code legal_case} (EJD + writing file). Idempotente:
 * si ya se promovió, devuelve el mismo id.
 */
@Service
public class BorradorPromocionService {

  private final ExpedienteBorradorStore borradores;
  private final LegalCaseRepository legalCases;
  private final ObjectProvider<CaseService> caseServices;
  private final ObjectProvider<ExpedienteSeguimientoService> seguimiento;
  /** Opcional (setter): las condiciones del caso del borrador pasan al expediente. */
  private ObjectProvider<com.lexia.api.modules.expedientes.requisitos.CondicionesCasoService> condiciones;

  /** Opcional (setter): los comparecientes del borrador pasan al expediente. */
  private ObjectProvider<com.lexia.api.modules.expedientes.comparecientes.ComparecientesService>
      comparecientes;

  @org.springframework.beans.factory.annotation.Autowired
  void setComparecientes(
      ObjectProvider<com.lexia.api.modules.expedientes.comparecientes.ComparecientesService>
          comparecientes) {
    this.comparecientes = comparecientes;
  }

  @org.springframework.beans.factory.annotation.Autowired
  void setCondiciones(
      ObjectProvider<com.lexia.api.modules.expedientes.requisitos.CondicionesCasoService> condiciones) {
    this.condiciones = condiciones;
  }

  public BorradorPromocionService(
      ExpedienteBorradorStore borradores,
      LegalCaseRepository legalCases,
      ObjectProvider<CaseService> caseServices,
      ObjectProvider<ExpedienteSeguimientoService> seguimiento) {
    this.borradores = borradores;
    this.legalCases = legalCases;
    this.caseServices = caseServices;
    this.seguimiento = seguimiento;
  }

  @Transactional
  public CaseDetailItem promover(PromoverBorradorRequest request) {
    if (request == null || request.draftId() == null) {
      throw ApiException.badRequest("draftId es obligatorio.");
    }
    UUID caseId = asegurarExpediente(request.draftId(), request);
    CaseService cases = requireCases();
    return cases.getCase(caseId);
  }

  /** Id oficial sin promover: el expediente, o el expediente al que ya se promovió el borrador. */
  @Transactional(readOnly = true)
  public java.util.Optional<UUID> expedienteOficial(UUID id) {
    UUID tenantId = AuthContext.require().tenantId();
    if (legalCases.findByIdAndTenantIdAndDeletedAtIsNull(id, tenantId).isPresent()) {
      return java.util.Optional.of(id);
    }
    return borradores
        .find(id, tenantId)
        .map(ExpedienteBorrador::getPromotedCaseId)
        .filter(c -> legalCases.findByIdAndTenantIdAndDeletedAtIsNull(c, tenantId).isPresent());
  }

  /** Id oficial. Si {@code id} ya es expediente, lo devuelve. Si es borrador, lo promueve. */
  @Transactional
  public UUID asegurarExpediente(UUID id) {
    return asegurarExpediente(id, null);
  }

  private UUID asegurarExpediente(UUID id, PromoverBorradorRequest extra) {
    UUID tenantId = AuthContext.require().tenantId();
    if (legalCases.findByIdAndTenantIdAndDeletedAtIsNull(id, tenantId).isPresent()) {
      aplicarNumeroInstancia(id, extra);
      return id;
    }
    ExpedienteBorrador draft =
        borradores
            .find(id, tenantId)
            .orElseThrow(() -> ApiException.notFound("Expediente no encontrado."));
    if (draft.getPromotedCaseId() != null
        && legalCases
            .findByIdAndTenantIdAndDeletedAtIsNull(draft.getPromotedCaseId(), tenantId)
            .isPresent()) {
      aplicarNumeroInstancia(draft.getPromotedCaseId(), extra);
      return draft.getPromotedCaseId();
    }
    CaseDetailItem created =
        requireCases().createCase(toCreateRequest(draft, extra, compradorDe(tenantId, draft.getId())));
    borradores.marcarPromovido(draft.getId(), tenantId, created.id());
    seguimiento.ifAvailable(service -> service.vincularBorrador(draft.getId().toString(), created.id()));
    if (condiciones != null) {
      condiciones.ifAvailable(
          service -> service.moverDeBorrador(tenantId, draft.getId(), created.id()));
    }
    if (comparecientes != null) {
      comparecientes.ifAvailable(
          service -> service.moverDeBorrador(tenantId, draft.getId(), created.id()));
    }
    return created.id();
  }

  /**
   * El wizard manda el número de instancia al promover (paso 4 → 5). Si el expediente ya existía
   * (reintento, recarga) el número se aplica igual; sin número en la petición no se toca.
   */
  private void aplicarNumeroInstancia(UUID caseId, PromoverBorradorRequest extra) {
    String numero = extra == null ? null : blankToNull(extra.numeroInstancia());
    if (numero != null) {
      requireCases().actualizarNumeroInstancia(caseId, numero);
    }
  }

  private CaseService requireCases() {
    CaseService cases = caseServices.getIfAvailable();
    if (cases == null) {
      throw ApiException.badRequest("No se puede promover el borrador: persistencia no disponible.");
    }
    return cases;
  }

  /** Primer comprador del borrador: su nombre e identificación se usan si la petición no los trae. */
  private Compareciente compradorDe(UUID tenantId, UUID borradorId) {
    ComparecientesService svc = comparecientes == null ? null : comparecientes.getIfAvailable();
    if (svc == null) {
      return null;
    }
    return svc.filas(tenantId, borradorId).stream()
        .filter(c -> c.parteEnum() == RolCompareciente.Parte.COMPRADORA)
        .findFirst()
        .orElse(null);
  }

  private static CreateCaseRequest toCreateRequest(
      ExpedienteBorrador draft, PromoverBorradorRequest extra, Compareciente comprador) {
    String product = text(draft.getProductCode());
    String nombreComprador = comprador == null ? null : text(comprador.getNombres());
    String subject =
        first(extra == null ? null : extra.subject(), nombreComprador, "Escrituración BIESS");
    String client = first(extra == null ? null : extra.clientName(), nombreComprador, subject);
    String identificacion =
        first(
            extra == null ? null : extra.identification(),
            comprador == null ? null : comprador.getIdentificacion());
    String operation =
        first(
            extra == null ? null : extra.operationTypeCode(),
            "SUSTITUCION_HIPOTECA".equals(product) ? "HIPOTECA" : "COMPRAVENTA");
    return new CreateCaseRequest(
        subject,
        "Escrituración",
        "EJD",
        client,
        identificacion,
        extra == null ? null : blankToNull(extra.stage()),
        extra == null ? null : blankToNull(extra.priority()),
        extra == null ? null : blankToNull(extra.participants()),
        operation,
        product,
        draft.getIngestionMode(),
        text(draft.getCanton()),
        extra == null ? null : blankToNull(extra.numeroInstancia()));
  }

  private static String first(String... values) {
    for (String value : values) {
      if (StringUtils.hasText(value)) {
        return value.trim();
      }
    }
    return null;
  }

  private static String text(String value) {
    return StringUtils.hasText(value) ? value.trim() : null;
  }

  private static String blankToNull(String value) {
    return StringUtils.hasText(value) ? value.trim() : null;
  }
}
