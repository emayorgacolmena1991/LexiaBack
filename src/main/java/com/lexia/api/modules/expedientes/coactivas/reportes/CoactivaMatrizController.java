package com.lexia.api.modules.expedientes.coactivas.reportes;

import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaBandejaService;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizService.Descarga;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizService.EtapasVista;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizService.Vista;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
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
  private final CoactivaControlService control;

  public CoactivaMatrizController(CoactivaMatrizService service, CoactivaControlService control) {
    this.service = service;
    this.control = control;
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

  /** Control de juicios: una hoja por unidad coactiva con las columnas de trabajo de las abogadas. */
  @GetMapping("/control")
  public ResponseEntity<byte[]> controlJuicios(@RequestParam(required = false) List<String> oficina) {
    return xlsx(control.descargar(oficina));
  }

  @GetMapping("/control/vista")
  public CoactivaControlService.ControlVista controlVista(@RequestParam(required = false) List<String> oficina) {
    return control.vista(oficina);
  }

  // ---- Ver el Excel antes de descargarlo: se genera el mismo archivo y se devuelve como tabla ----

  @GetMapping("/matriz/excel-vista")
  public CoactivaExcelVista.Vista matrizExcelVista(
      @RequestParam(required = false) List<String> oficina,
      @RequestParam(required = false) UUID delegadoId,
      @RequestParam(required = false) String etapa,
      @RequestParam(required = false) String semaforo,
      @RequestParam(required = false) String estadoOperativo,
      @RequestParam(required = false) String q) {
    Descarga d = service.descargar(filtro(delegadoId, etapa, semaforo, estadoOperativo, q), oficina);
    return CoactivaExcelVista.leer(
        d.nombre(), d.bytes(), Map.of(CoactivaMatrizExcel.HOJA, 3, CoactivaMatrizExcel.HOJA_INTERVINIENTES, 1), 3);
  }

  @GetMapping("/etapas/excel-vista")
  public CoactivaExcelVista.Vista etapasExcelVista(
      @RequestParam(required = false) List<String> oficina,
      @RequestParam(required = false) YearMonth registrada,
      @RequestParam(required = false) YearMonth actualizada,
      @RequestParam(defaultValue = "false") boolean soloCambios) {
    Descarga d =
        service.descargarEtapas(filtro(null, null, null, null, null), oficina, registrada, actualizada, soloCambios);
    return CoactivaExcelVista.leer(d.nombre(), d.bytes(), Map.of(), 2);
  }

  @GetMapping("/control/excel-vista")
  public CoactivaExcelVista.Vista controlExcelVista(@RequestParam(required = false) List<String> oficina) {
    Descarga d = control.descargar(oficina);
    return CoactivaExcelVista.leer(d.nombre(), d.bytes(), Map.of(), 2);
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
