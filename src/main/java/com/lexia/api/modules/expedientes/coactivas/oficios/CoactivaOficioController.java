package com.lexia.api.modules.expedientes.coactivas.oficios;

import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.CrearOficio;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.DesdeMedidas;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.EditarOficio;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.OficioItem;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.Siguiente;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.VincularJuicios;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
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

  public CoactivaOficioController(CoactivaOficioService service, CoactivaOficioImportService importacion) {
    this.service = service;
    this.importacion = importacion;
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
  @GetMapping("/oficios/agrupables")
  public List<OficioItem> agrupables(
      @RequestParam String tipo,
      @RequestParam(required = false) LocalDate fechaProvidencia,
      @RequestParam(required = false) String oficinaCodigo) {
    return service.agrupables(tipo, fechaProvidencia, oficinaCodigo);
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
