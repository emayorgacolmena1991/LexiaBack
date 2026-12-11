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
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/coactivas/reportes")
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaMatrizController {

  private static final MediaType XLSX =
      MediaType.parseMediaType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");

  private static final MediaType ZIP = MediaType.parseMediaType("application/zip");

  private final CoactivaMatrizService service;
  private final CoactivaControlService control;
  private final CoactivaInformeVistaService vistas;
  private final CoactivaInformeMensualService mensual;

  public CoactivaMatrizController(
      CoactivaMatrizService service,
      CoactivaControlService control,
      CoactivaInformeVistaService vistas,
      CoactivaInformeMensualService mensual) {
    this.service = service;
    this.control = control;
    this.vistas = vistas;
    this.mensual = mensual;
  }

  // ---- Informe del mes: uno para todo el estudio, armado oficina por oficina ----

  @GetMapping("/informe-mensual")
  public CoactivaInformeMensualService.InformeDelMes informeDelMes(@RequestParam(required = false) YearMonth periodo) {
    return mensual.delMes(periodo);
  }

  @PostMapping("/informe-mensual")
  public CoactivaInformeMensualService.InformeItem crearInforme(
      @RequestBody CoactivaInformeMensualService.CrearInforme body) {
    return mensual.crear(body);
  }

  /** Agrega la oficina al informe con la foto de sus filas; si ya estaba, la actualiza. */
  @PutMapping("/informe-mensual/{id}/oficinas/{oficina}")
  public CoactivaInformeMensualService.InformeItem guardarOficina(@PathVariable UUID id, @PathVariable String oficina) {
    return mensual.guardarOficina(id, oficina);
  }

  @DeleteMapping("/informe-mensual/{id}/oficinas/{oficina}")
  public CoactivaInformeMensualService.InformeItem quitarOficina(@PathVariable UUID id, @PathVariable String oficina) {
    return mensual.quitarOficina(id, oficina);
  }

  @PostMapping("/informe-mensual/{id}/entregar")
  public CoactivaInformeMensualService.InformeItem entregarInforme(@PathVariable UUID id) {
    return mensual.entregar(id);
  }

  // ---- Informe mensual (BASE GENERAL): una oficina por archivo, mes, búsqueda y columnas ----

  /**
   * Sin {@code columna}: el informe oficial de 43 columnas de la oficina pedida o, sin {@code oficina},
   * un .zip con un Excel por oficina del informe. Con columnas: filtro del informe completo, un solo
   * Excel con esas columnas (de la oficina o de todas las del informe); {@code vista} va en el nombre.
   */
  @GetMapping("/informe")
  public ResponseEntity<byte[]> informe(
      @RequestParam(required = false) YearMonth periodo,
      @RequestParam(required = false) String oficina,
      @RequestParam(required = false) String q,
      @RequestParam(required = false) List<String> columna,
      @RequestParam(required = false) String vista) {
    Descarga d = service.descargarInforme(new CoactivaMatrizService.InformePedido(periodo, oficina, q, columna, vista));
    return ResponseEntity.ok()
        .header(
            HttpHeaders.CONTENT_DISPOSITION,
            ContentDisposition.attachment().filename(d.nombre(), StandardCharsets.UTF_8).build().toString())
        .contentType(d.nombre().endsWith(".zip") ? ZIP : XLSX)
        .body(d.bytes());
  }

  @GetMapping("/informe/vista")
  public CoactivaMatrizService.InformeVista informeVista(
      @RequestParam(required = false) YearMonth periodo,
      @RequestParam(required = false) String oficina,
      @RequestParam(required = false) String q,
      @RequestParam(required = false) List<String> columna,
      @RequestParam(required = false) String vista) {
    return service.vistaInforme(new CoactivaMatrizService.InformePedido(periodo, oficina, q, columna, vista));
  }

  @GetMapping("/informe/columnas")
  public List<CoactivaMatrizService.ColumnaItem> informeColumnas() {
    return service.columnasInforme();
  }

  @GetMapping("/vistas")
  public List<CoactivaInformeVistaService.VistaItem> misVistas() {
    return vistas.mias();
  }

  /** Crea la vista o, si ya existe una con ese nombre, le cambia las columnas. */
  @PostMapping("/vistas")
  public CoactivaInformeVistaService.VistaItem guardarVista(@RequestBody CoactivaInformeVistaService.GuardarVista body) {
    return vistas.guardar(body);
  }

  @DeleteMapping("/vistas/{id}")
  public ResponseEntity<Void> borrarVista(@PathVariable UUID id) {
    vistas.borrar(id);
    return ResponseEntity.noContent().build();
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
      @RequestParam(required = false) UUID delegadoId,
      @RequestParam(required = false) YearMonth registrada,
      @RequestParam(required = false) YearMonth actualizada,
      @RequestParam(defaultValue = "false") boolean soloCambios) {
    return xlsx(service.descargarEtapas(filtro(delegadoId, null, null, null, null), oficina, registrada, actualizada, soloCambios));
  }

  @GetMapping("/etapas/vista")
  public EtapasVista etapasVista(
      @RequestParam(required = false) List<String> oficina,
      @RequestParam(required = false) UUID delegadoId,
      @RequestParam(required = false) YearMonth registrada,
      @RequestParam(required = false) YearMonth actualizada,
      @RequestParam(defaultValue = "false") boolean soloCambios) {
    return service.vistaEtapas(filtro(delegadoId, null, null, null, null), oficina, registrada, actualizada, soloCambios);
  }

  /** Control de juicios: una hoja por unidad coactiva con las columnas de trabajo de las abogadas. */
  @GetMapping("/control")
  public ResponseEntity<byte[]> controlJuicios(
      @RequestParam(required = false) List<String> oficina, @RequestParam(required = false) UUID delegadoId) {
    return xlsx(control.descargar(oficina, delegadoId));
  }

  @GetMapping("/control/vista")
  public CoactivaControlService.ControlVista controlVista(
      @RequestParam(required = false) List<String> oficina, @RequestParam(required = false) UUID delegadoId) {
    return control.vista(oficina, delegadoId);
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
      @RequestParam(required = false) UUID delegadoId,
      @RequestParam(required = false) YearMonth registrada,
      @RequestParam(required = false) YearMonth actualizada,
      @RequestParam(defaultValue = "false") boolean soloCambios) {
    Descarga d =
        service.descargarEtapas(filtro(delegadoId, null, null, null, null), oficina, registrada, actualizada, soloCambios);
    return CoactivaExcelVista.leer(d.nombre(), d.bytes(), Map.of(), 2);
  }

  @GetMapping("/control/excel-vista")
  public CoactivaExcelVista.Vista controlExcelVista(
      @RequestParam(required = false) List<String> oficina, @RequestParam(required = false) UUID delegadoId) {
    Descarga d = control.descargar(oficina, delegadoId);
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
