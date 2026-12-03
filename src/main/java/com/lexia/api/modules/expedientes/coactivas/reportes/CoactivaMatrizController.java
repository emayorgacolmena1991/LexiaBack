package com.lexia.api.modules.expedientes.coactivas.reportes;

import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaBandejaService;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizService.Descarga;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizService.EtapasVista;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizService.Vista;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/coactivas/reportes")
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaMatrizController {

  private static final MediaType XLSX =
      MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

  private final CoactivaMatrizService service;

  public CoactivaMatrizController(CoactivaMatrizService service) {
    this.service = service;
  }

  /**
   * Mismos filtros que la bandeja. {@code oficina} se puede repetir para juntar varias oficinas en
   * la misma hoja; sin oficinas salen todas.
   */
  @GetMapping("/matriz")
  public ResponseEntity<byte[]> matriz(
      @RequestParam(required = false) List<String> oficina,
      @RequestParam(required = false) UUID delegadoId,
      @RequestParam(required = false) String etapa,
      @RequestParam(required = false) String semaforo,
      @RequestParam(required = false) String estadoOperativo,
      @RequestParam(required = false) String q) {
    Descarga descarga = service.descargar(filtro(delegadoId, etapa, semaforo, estadoOperativo, q), oficina);
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(descarga.nombre(), StandardCharsets.UTF_8).build().toString())
        .contentType(XLSX)
        .body(descarga.bytes());
  }

  /** Las mismas filas que el Excel (columnas principales) para revisarlas antes de descargar. */
  @GetMapping("/matriz/vista")
  public Vista vista(
      @RequestParam(required = false) List<String> oficina,
      @RequestParam(required = false) UUID delegadoId,
      @RequestParam(required = false) String etapa,
      @RequestParam(required = false) String semaforo,
      @RequestParam(required = false) String estadoOperativo,
      @RequestParam(required = false) String q) {
    return service.vista(filtro(delegadoId, etapa, semaforo, estadoOperativo, q), oficina);
  }

  /**
   * Informe de etapas procesales: compara la etapa de cada juicio al cierre de dos meses
   * ({@code registrada} y {@code actualizada}, formato AAAA-MM). Por defecto, mes anterior y actual.
   */
  @GetMapping("/etapas")
  public ResponseEntity<byte[]> etapas(
      @RequestParam(required = false) List<String> oficina,
      @RequestParam(required = false) YearMonth registrada,
      @RequestParam(required = false) YearMonth actualizada,
      @RequestParam(defaultValue = "false") boolean soloCambios) {
    return xlsx(service.descargarEtapas(filtro(null, null, null, null, null), oficina, registrada, actualizada, soloCambios));
  }

  @GetMapping("/etapas/vista")
  public EtapasVista etapasVista(
      @RequestParam(required = false) List<String> oficina,
      @RequestParam(required = false) YearMonth registrada,
      @RequestParam(required = false) YearMonth actualizada,
      @RequestParam(defaultValue = "false") boolean soloCambios) {
    return service.vistaEtapas(filtro(null, null, null, null, null), oficina, registrada, actualizada, soloCambios);
  }

  private static ResponseEntity<byte[]> xlsx(Descarga descarga) {
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(descarga.nombre(), StandardCharsets.UTF_8).build().toString())
        .contentType(XLSX)
        .body(descarga.bytes());
  }

  private static CoactivaBandejaService.Filtro filtro(
      UUID delegadoId, String etapa, String semaforo, String estadoOperativo, String q) {
    return new CoactivaBandejaService.Filtro(null, delegadoId, etapa, semaforo, estadoOperativo, q, null);
  }
}
