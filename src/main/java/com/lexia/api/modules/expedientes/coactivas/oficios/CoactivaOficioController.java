package com.lexia.api.modules.expedientes.coactivas.oficios;

import com.lexia.api.common.api.Descargas;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.CrearOficio;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.DesdeMedidas;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.RegistrarOficio;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.EditarOficio;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.EditarOficioCompleto;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.NuevoOficio;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.OficioItem;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.Siguiente;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.VincularJuicios;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** Oficios SB, SEPS, LEV, EMB, MDT, tránsito y EBI. Los permisos se comprueban en los servicios. */
@RestController
@RequestMapping("/api/v1/coactivas")
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaOficioController {

  private final CoactivaOficioService service;
  private final CoactivaOficioImportService importacion;
  private final CoactivaOficioExportService exportacion;
  private static final MediaType XLSX =
      MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

  public CoactivaOficioController(
      CoactivaOficioService service, CoactivaOficioImportService importacion, CoactivaOficioExportService exportacion) {
    this.service = service;
    this.importacion = importacion;
    this.exportacion = exportacion;
  }

  @GetMapping("/oficios")
  public List<OficioItem> listar(
      @RequestParam(required = false) Integer anio,
      @RequestParam(required = false) String tipo,
      @RequestParam(required = false) String oficina,
      @RequestParam(defaultValue = "false") boolean revision) {
    return service.listar(anio, tipo, oficina, revision);
  }

  @GetMapping("/expedientes/{expedienteId}/oficios")
  public List<OficioItem> delExpediente(@PathVariable UUID expedienteId) {
    return service.delExpediente(expedienteId);
  }

  @GetMapping("/oficios/siguiente")
  public Siguiente siguiente(@RequestParam String tipo, @RequestParam(required = false) Integer anio) {
    return service.siguiente(tipo, anio);
  }

  /** Oficios que se pueden agrupar con uno de medidas: mismo tipo, fecha de providencia y oficina, sin envío. */
  @GetMapping("/expedientes/{expedienteId}/cedula-deudor")
  public CoactivaOficioDtos.CedulaDeudor cedulaDeudor(@PathVariable UUID expedienteId) {
    return service.cedulaDeudor(expedienteId);
  }

  @GetMapping("/oficios/juicios-por-providencia")
  public List<UUID> juiciosPorProvidencia(@RequestParam String oficina, @RequestParam LocalDate fecha) {
    return service.juiciosPorProvidencia(oficina, fecha);
  }

  @GetMapping("/oficios/agrupables")
  public List<OficioItem> agrupables(
      @RequestParam String tipo,
      @RequestParam(required = false) LocalDate fechaProvidencia,
      @RequestParam(required = false) String oficinaCodigo) {
    return service.agrupables(tipo, fechaProvidencia, oficinaCodigo);
  }

  /** Registro a mano: número reservado (por defecto) o número especial. */
  @PostMapping("/oficios/nuevo")
  public OficioItem registrarOficio(@RequestBody RegistrarOficio body) {
    return service.registrarManual(body);
  }

  /**
   * Excel de la matriz NUMERO DE OFICIOS por año y oficina. Con {@code tipo} (pestaña: SB, SEPS, LEV, EMB, MDT,
   * TRANSITO, EBI) sale solo esa hoja; sin él, las siete.
   */
  @GetMapping("/oficios/exportar")
  public ResponseEntity<byte[]> exportar(
      @RequestParam(required = false) Integer anio,
      @RequestParam(required = false) String oficina,
      @RequestParam(required = false) String tipo) {
    int y = anio != null ? anio : java.time.LocalDate.now(ZoneId.of("America/Guayaquil")).getYear();
    CoactivaOficioExportService.Exportacion x = exportacion.exportar(y, oficina, tipo);
    return ResponseEntity.ok()
        .header(HttpHeaders.CONTENT_DISPOSITION, Descargas.adjunto(x.nombre()))
        .contentType(XLSX)
        .body(x.contenido());
  }

  @PostMapping("/oficios/completo")
  public OficioItem crearCompleto(@RequestBody NuevoOficio body) {
    return service.crearCompleto(body);
  }

  @PostMapping("/oficios/desde-medidas")
  public OficioItem desdeMedidas(@RequestBody DesdeMedidas body) {
    return service.desdeMedidas(body);
  }

  @PostMapping("/oficios")
  public OficioItem crear(@RequestBody CrearOficio body) {
    return service.crear(body);
  }

  @PutMapping("/oficios/{id}")
  public OficioItem editar(@PathVariable UUID id, @RequestBody EditarOficio body) {
    return service.editar(id, body);
  }

  /** Edición completa de un oficio registrado (ficha, número corregido y líneas de embargo). */
  @PutMapping("/oficios/{id}/completo")
  public OficioItem editarCompleto(@PathVariable UUID id, @RequestBody EditarOficioCompleto body) {
    return service.editarCompleto(id, body);
  }

  @PostMapping("/oficios/{id}/revisado")
  public OficioItem revisado(@PathVariable UUID id) {
    return service.marcarRevisado(id);
  }

  @PostMapping("/oficios/{id}/expedientes")
  public OficioItem vincular(@PathVariable UUID id, @RequestBody VincularJuicios body) {
    return service.vincular(id, body == null ? null : body.expedienteIds());
  }

  @PostMapping("/oficios/{id}/expedientes/{expedienteId}/confirmar")
  public OficioItem confirmar(@PathVariable UUID id, @PathVariable UUID expedienteId) {
    return service.confirmar(id, expedienteId);
  }

  @DeleteMapping("/oficios/{id}/expedientes/{expedienteId}")
  public OficioItem desvincular(@PathVariable UUID id, @PathVariable UUID expedienteId) {
    return service.desvincular(id, expedienteId);
  }

  @PostMapping(value = "/oficios/importar", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
  public CoactivaOficioImportService.Reporte importar(
      @RequestPart("file") MultipartFile file, @RequestParam(defaultValue = "false") boolean simular) {
    return importacion.importar(file, simular);
  }
}
