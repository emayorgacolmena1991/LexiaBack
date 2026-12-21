package com.lexia.api.modules.expedientes.coactivas.honorarios;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.CoactivaPermisos;
import com.lexia.api.modules.expedientes.coactivas.CoactivaTexto;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaAnexosImagen;
import com.lexia.api.modules.expedientes.coactivas.archivos.CoactivaArchivo;
import com.lexia.api.modules.expedientes.coactivas.archivos.CoactivaArchivoRepository;
import com.lexia.api.modules.expedientes.coactivas.archivos.CoactivaArchivoStorage;
import com.lexia.api.modules.expedientes.coactivas.archivos.CoactivaArchivoStorage.StoredFile;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegado;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegadoRepository;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaActuacionDtos.HonorariosResponse;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaHonorarios;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteService;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoDtos.AbonoItem;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoDtos.AnexoItem;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoDtos.AbonoRequest;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoDtos.AbonosResponse;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaHonorariosService.Tasas;
import com.lexia.api.modules.identity.AuthorizationService;
import java.io.InputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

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
  private final CoactivaAbonoAnexoRepository anexos;
  private final CoactivaArchivoRepository archivos;
  private final CoactivaArchivoStorage storage;
  private final CoactivaDelegadoRepository delegados;

  /** Máximo de comprobantes por abono y tamaño máximo de cada imagen. */
  static final int MAX_ANEXOS_POR_ABONO = 10;
  static final long TAMANO_MAX_ANEXO = 10L * 1024 * 1024;

  public CoactivaAbonoService(
      CoactivaAbonoRepository abonos,
      CoactivaHonorariosService honorarios,
      CoactivaExpedienteService expedientes,
      AuthorizationService authorization,
      CoactivaAbonoAnexoRepository anexos,
      CoactivaArchivoRepository archivos,
      CoactivaArchivoStorage storage,
      CoactivaDelegadoRepository delegados) {
    this.abonos = abonos;
    this.honorarios = honorarios;
    this.expedientes = expedientes;
    this.authorization = authorization;
    this.anexos = anexos;
    this.archivos = archivos;
    this.storage = storage;
    this.delegados = delegados;
  }

  /** Delegado (abogado) responsable del expediente; null si no tiene. */
  private CoactivaDelegado delegadoDe(UUID tenantId, CoactivaExpediente expediente) {
    if (expediente.getDelegadoId() == null) {
      return null;
    }
    return delegados
        .findByIdAndTenantIdAndDeletedAtIsNull(expediente.getDelegadoId(), tenantId)
        .orElse(null);
  }

  @Transactional(readOnly = true)
  public List<AnexoItem> listarAnexos(UUID expedienteId, UUID abonoId) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    expedientes.require(tenantId, expedienteId);
    requireAbono(tenantId, expedienteId, abonoId);
    return anexos.findByTenantIdAndAbonoIdAndDeletedAtIsNullOrderByOrdenAsc(tenantId, abonoId).stream()
        .map(a -> archivos.findByIdAndTenantIdAndDeletedAtIsNull(a.getArchivoId(), tenantId)
            .map(f -> toItem(a, f)))
        .flatMap(Optional::stream)
        .toList();
  }

  /** Adjunta una imagen (JPG o PNG) como comprobante del abono. Queda como evidencia del expediente. */
  @Transactional
  public AnexoItem subirAnexo(UUID expedienteId, UUID abonoId, MultipartFile file) {
    authorization.requirePermission(CoactivaPermisos.FINANCIERO);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    expedientes.require(tenantId, expedienteId);
    requireAbono(tenantId, expedienteId, abonoId);
    if (file == null || file.isEmpty()) {
      throw ApiException.badRequest("Adjunta una imagen del comprobante.");
    }
    if (file.getSize() > TAMANO_MAX_ANEXO) {
      throw ApiException.badRequest("La imagen supera 10 MB.");
    }
    String mime = mimePorFirma(file);
    long existentes = anexos.countByTenantIdAndAbonoIdAndDeletedAtIsNull(tenantId, abonoId);
    if (existentes >= MAX_ANEXOS_POR_ABONO) {
      throw ApiException.conflict("Un abono admite máximo " + MAX_ANEXOS_POR_ABONO + " comprobantes.");
    }
    UUID archivoId = UUID.randomUUID();
    StoredFile stored = storage.store(tenantId, archivoId, file);
    String nombre =
        CoactivaTexto.truncate(file.getOriginalFilename() == null ? "comprobante" : file.getOriginalFilename(), 400);
    CoactivaArchivo archivo =
        CoactivaArchivo.create(
            archivoId,
            tenantId,
            "EVIDENCIA",
            nombre,
            mime,
            stored.size(),
            stored.sha256(),
            stored.path(),
            principal.userId());
    archivo.vincularExpediente(expedienteId);
    archivos.save(archivo);
    CoactivaAbonoAnexo anexo =
        anexos.save(
            CoactivaAbonoAnexo.vincular(
                tenantId, abonoId, archivoId, (int) existentes + 1, principal.userId()));
    return toItem(anexo, archivo);
  }

  @Transactional
  public void quitarAnexo(UUID expedienteId, UUID abonoId, UUID anexoId) {
    authorization.requirePermission(CoactivaPermisos.FINANCIERO);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    expedientes.require(tenantId, expedienteId);
    requireAbono(tenantId, expedienteId, abonoId);
    CoactivaAbonoAnexo anexo =
        anexos
            .findByIdAndTenantIdAndAbonoIdAndDeletedAtIsNull(anexoId, tenantId, abonoId)
            .orElseThrow(() -> ApiException.notFound("El comprobante no existe en este abono."));
    anexo.quitar();
    anexos.save(anexo);
    archivos.findByIdAndTenantIdAndDeletedAtIsNull(anexo.getArchivoId(), tenantId)
        .ifPresent(CoactivaArchivo::softDelete);
  }

  private CoactivaAbono requireAbono(UUID tenantId, UUID expedienteId, UUID abonoId) {
    return abonos
        .findByIdAndTenantIdAndExpedienteIdAndDeletedAtIsNull(abonoId, tenantId, expedienteId)
        .orElseThrow(() -> ApiException.notFound("El abono no existe en este expediente."));
  }

  /** Solo JPG o PNG: se valida por la firma del archivo, no por el nombre ni el tipo declarado. */
  private static String mimePorFirma(MultipartFile file) {
    byte[] cabecera;
    try (InputStream in = file.getInputStream()) {
      cabecera = in.readNBytes(4);
    } catch (IOException ex) {
      throw ApiException.badRequest("No se pudo leer la imagen.");
    }
    Integer tipo = CoactivaAnexosImagen.tipoImagen(cabecera);
    if (tipo == null) {
      throw ApiException.badRequest("Solo se aceptan imágenes JPG o PNG.");
    }
    return tipo == org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_PNG ? "image/png" : "image/jpeg";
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
    Tasas tasas = honorarios.tasasDelegadoHoy(tenantId, delegadoDe(tenantId, expediente));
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
    CoactivaExpediente expediente = expedientes.require(tenantId, expedienteId);

    String comprobante = request.comprobante().trim();
    if (abonos.existsByTenantIdAndExpedienteIdAndComprobanteAndDeletedAtIsNull(
        tenantId, expedienteId, comprobante)) {
      throw ApiException.conflict("Ya hay un abono registrado con el comprobante " + comprobante + ".");
    }

    BigDecimal monto = request.monto().setScale(2, RoundingMode.HALF_UP);
    Tasas tasas =
        honorarios.tasasDelegado(tenantId, delegadoDe(tenantId, expediente), request.fecha());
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

  private static AnexoItem toItem(CoactivaAbonoAnexo a, CoactivaArchivo f) {
    return new AnexoItem(
        a.getId(), a.getArchivoId(), f.getNombreOriginal(), f.getTamanoBytes(), a.getOrden(), a.getCreadoAt());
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
