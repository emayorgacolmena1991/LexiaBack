package com.lexia.api.modules.expedientes.coactivas.honorarios;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.CoactivaPermisos;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaActuacionDtos.HonorariosResponse;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaHonorarios;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteService;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoDtos.AbonoItem;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoDtos.AbonoRequest;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoDtos.AbonosResponse;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaHonorariosService.Tasas;
import com.lexia.api.modules.identity.AuthorizationService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Registra abonos por expediente. Al registrar, calcula los honorarios con las tasas vigentes a la
 * fecha del abono y los guarda, para que los documentos no cambien si luego cambia la tasa.
 */
@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaAbonoService {

  private final CoactivaAbonoRepository abonos;
  private final CoactivaHonorariosService honorarios;
  private final CoactivaExpedienteService expedientes;
  private final AuthorizationService authorization;


  public CoactivaAbonoService(
      CoactivaAbonoRepository abonos,
      CoactivaHonorariosService honorarios,
      CoactivaExpedienteService expedientes,
      AuthorizationService authorization) {
    this.abonos = abonos;
    this.honorarios = honorarios;
    this.expedientes = expedientes;
    this.authorization = authorization;
  }

  @Transactional(readOnly = true)
  public AbonosResponse listar(UUID expedienteId) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    AuthPrincipal principal = AuthContext.require();
    expedientes.require(principal.tenantId(), expedienteId);
    List<CoactivaAbono> lista =
        abonos.findByTenantIdAndExpedienteIdAndDeletedAtIsNullOrderByFechaAscCreadoAtAsc(
            principal.tenantId(), expedienteId);
    BigDecimal retenido =
        lista.stream().map(CoactivaAbono::getMonto).reduce(BigDecimal.ZERO, BigDecimal::add);
    return new AbonosResponse(
        retenido.setScale(2, RoundingMode.HALF_UP),
        lista.stream().map(CoactivaAbonoService::toItem).toList());
  }

  /** Resumen de honorarios del expediente para la pestaña Honorarios. */
  @Transactional(readOnly = true)
  public HonorariosResponse resumenHonorarios(UUID expedienteId) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    CoactivaExpediente expediente = expedientes.require(tenantId, expedienteId);
    List<CoactivaAbono> lista =
        abonos.findByTenantIdAndExpedienteIdAndDeletedAtIsNullOrderByFechaAscCreadoAtAsc(tenantId, expedienteId);
    BigDecimal retenido =
        lista.stream().map(CoactivaAbono::getMonto).reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal hon =
        lista.stream().map(CoactivaAbono::getHonorariosTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    Tasas tasas = honorarios.tasasHoy(tenantId);
    return new HonorariosResponse(
        true,
        lista.isEmpty() ? "Sin abonos registrados." : null,
        expediente.getMontoOriginal(),
        retenido.setScale(2, RoundingMode.HALF_UP),
        tasas.tasaHonorarios(),
        hon.setScale(2, RoundingMode.HALF_UP));
  }

  @Transactional
  public AbonoItem registrar(UUID expedienteId, AbonoRequest request) {
    authorization.requirePermission(CoactivaPermisos.FINANCIERO);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    expedientes.require(tenantId, expedienteId);

    String comprobante = request.comprobante().trim();
    if (abonos.existsByTenantIdAndExpedienteIdAndComprobanteAndDeletedAtIsNull(
        tenantId, expedienteId, comprobante)) {
      throw ApiException.conflict("Ya hay un abono registrado con el comprobante " + comprobante + ".");
    }

    BigDecimal monto = request.monto().setScale(2, RoundingMode.HALF_UP);
    Tasas tasas = honorarios.tasasEn(tenantId, request.fecha());
    CoactivaHonorarios calculo =
        CoactivaHonorarios.desdeAbono(monto, tasas.tasaHonorarios(), tasas.tasaIva());

    CoactivaAbono abono =
        abonos.save(
            CoactivaAbono.registrar(
                tenantId,
                expedienteId,
                monto,
                request.fecha(),
                comprobante,
                tasas.tasaHonorarios(),
                tasas.tasaIva(),
                calculo.subtotal(),
                calculo.iva(),
                calculo.total(),
                principal.userId()));
    return toItem(abono);
  }

  private static AbonoItem toItem(CoactivaAbono a) {
    return new AbonoItem(
        a.getId(),
        a.getMonto(),
        a.getFecha(),
        a.getComprobante(),
        a.getTasaHonorarios(),
        a.getTasaIva(),
        a.getHonorariosBase(),
        a.getHonorariosIva(),
        a.getHonorariosTotal());
  }
}
