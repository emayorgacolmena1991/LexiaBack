package com.lexia.api.modules.expedientes.coactivas.honorarios;

import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.CoactivaPermisos;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegado;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaHonorariosDtos.HonorariosItem;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaHonorariosDtos.HonorariosRequest;
import com.lexia.api.modules.identity.AuthorizationService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lee y guarda las tasas de honorarios con vigencia. Sin fila guardada, usa 15 % y 15 % IVA. */
@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaHonorariosService {

  public static final BigDecimal TASA_POR_DEFECTO = new BigDecimal("15.00");

  /** Tasas aplicables a una fecha; usado al generar documentos. */
  public record Tasas(BigDecimal tasaHonorarios, BigDecimal tasaIva) {}

  private final CoactivaParametroHonorariosRepository repo;
  private final AuthorizationService authorization;
  private final ZoneId zona;

  public CoactivaHonorariosService(
      CoactivaParametroHonorariosRepository repo,
      AuthorizationService authorization,
      @Value("${lexia.coactivas.plantillas.zona-horaria:America/Guayaquil}") String zonaHoraria) {
    this.repo = repo;
    this.authorization = authorization;
    this.zona = ZoneId.of(zonaHoraria);
  }

  /** Tasas vigentes a la fecha indicada. Sin vigencia guardada, 15 % y 15 %. */
  @Transactional(readOnly = true)
  public Tasas tasasEn(UUID tenantId, LocalDate fecha) {
    List<CoactivaParametroHonorarios> vigentes = repo.vigentesEn(tenantId, fecha);
    if (vigentes.isEmpty()) {
      return new Tasas(TASA_POR_DEFECTO, TASA_POR_DEFECTO);
    }
    CoactivaParametroHonorarios p = vigentes.get(0);
    return new Tasas(p.getTasaHonorarios(), p.getTasaIva());
  }

  /**
   * Tasas del abogado responsable del expediente: las propias del delegado si las tiene; si no, las
   * globales vigentes a la fecha.
   */
  @Transactional(readOnly = true)
  public Tasas tasasDelegado(UUID tenantId, CoactivaDelegado delegado, LocalDate fecha) {
    if (delegado != null && delegado.tieneTasasPropias()) {
      return new Tasas(delegado.getTasaHonorarios(), delegado.getTasaIva());
    }
    return tasasEn(tenantId, fecha);
  }

  /** Igual que {@link #tasasDelegado}, a la fecha de hoy en la zona horaria configurada. */
  @Transactional(readOnly = true)
  public Tasas tasasDelegadoHoy(UUID tenantId, CoactivaDelegado delegado) {
    return tasasDelegado(tenantId, delegado, LocalDate.now(zona));
  }

  /** Tasas vigentes hoy, en la zona horaria configurada. */
  @Transactional(readOnly = true)
  public Tasas tasasHoy(UUID tenantId) {
    return tasasEn(tenantId, LocalDate.now(zona));
  }

  @Transactional(readOnly = true)
  public HonorariosItem vigente() {
    authorization.requirePermission(CoactivaPermisos.CONFIGURAR);
    UUID tenantId = AuthContext.require().tenantId();
    List<CoactivaParametroHonorarios> vigentes = repo.vigentesEn(tenantId, LocalDate.now(zona));
    if (vigentes.isEmpty()) {
      return new HonorariosItem(TASA_POR_DEFECTO, TASA_POR_DEFECTO, null, true);
    }
    return toItem(vigentes.get(0));
  }

  /**
   * Guarda nuevas tasas desde hoy. La vigencia abierta se cierra el día anterior. Si ya empezó
   * hoy, se corrige en lugar de crear otra (la tabla no admite dos vigencias que empiecen el mismo
   * día).
   */
  @Transactional
  public HonorariosItem guardar(HonorariosRequest request) {
    authorization.requirePermission(CoactivaPermisos.CONFIGURAR);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    UUID userId = principal.userId();
    LocalDate hoy = LocalDate.now(zona);
    BigDecimal honorarios = escala(request.tasaHonorarios());
    BigDecimal iva = escala(request.tasaIva());

    Optional<CoactivaParametroHonorarios> abierta =
        repo.findFirstByTenantIdAndVigenteHastaIsNullOrderByVigenteDesdeDesc(tenantId);
    if (abierta.isPresent() && abierta.get().getVigenteDesde().equals(hoy)) {
      abierta.get().cambiarTasas(honorarios, iva, userId);
      return toItem(abierta.get());
    }
    abierta.ifPresent(p -> p.cerrarEl(hoy.minusDays(1), userId));
    CoactivaParametroHonorarios nueva =
        repo.save(CoactivaParametroHonorarios.abrir(tenantId, honorarios, iva, hoy, userId));
    return toItem(nueva);
  }

  private static BigDecimal escala(BigDecimal valor) {
    return valor.setScale(2, RoundingMode.HALF_UP);
  }

  private static HonorariosItem toItem(CoactivaParametroHonorarios p) {
    return new HonorariosItem(p.getTasaHonorarios(), p.getTasaIva(), p.getVigenteDesde(), false);
  }
}
