package com.lexia.api.modules.expedientes.coactivas.oficios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficina;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficinaRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipante;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipanteRepository;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioExcel.Fila;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioSugerencias.Candidato;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioSugerencias.Pedido;
import com.lexia.api.modules.identity.AuthorizationService;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.web.MockMultipartFile;

/** Importador: agencia de la sucursal, vínculos por juicio, sugerencias, simulación, reimportación. */
class CoactivaOficioImportServiceTest {

  private final UUID tenant = UUID.randomUUID();
  private final UUID usuario = UUID.randomUUID();
  private final UUID expJuicio = UUID.randomUUID();
  private final UUID expCedula = UUID.randomUUID();
  private final UUID expFecha = UUID.randomUUID();

  private CoactivaOficioRepository oficios;
  private CoactivaOficioExpedienteRepository vinculos;
  private CoactivaOficioEmbargoRepository lineas;
  private CoactivaOficioSugerencias sugerencias;
  private CoactivaOficioImportService service;

  @BeforeEach
  void preparar() {
    oficios = mock(CoactivaOficioRepository.class);
    vinculos = mock(CoactivaOficioExpedienteRepository.class);
    lineas = mock(CoactivaOficioEmbargoRepository.class);
    sugerencias = mock(CoactivaOficioSugerencias.class);
    CoactivaOficinaRepository oficinas = mock(CoactivaOficinaRepository.class);
    List<CoactivaOficina> catalogo =
        List.of(oficina("PORTOVIEJO", "Portoviejo"), oficina("CHONE", "Chone"), oficina("GUAYAQUIL", "Guayaquil"),
            oficina("EL_CARMEN", "El Carmen"));
    when(oficinas.findByTenantIdOrderBySortOrderAscNombreAsc(tenant)).thenReturn(catalogo);
    CoactivaExpedienteRepository expedientes = mock(CoactivaExpedienteRepository.class);
    CoactivaExpediente e = mock(CoactivaExpediente.class);
    when(e.getId()).thenReturn(expJuicio);
    when(e.getNroJuicio()).thenReturn("099-2099-00002");
    when(expedientes.findByTenantIdAndNroJuicioInAndDeletedAtIsNull(eq(tenant), anyCollection())).thenReturn(List.of(e));
    CoactivaParticipanteRepository participantes = mock(CoactivaParticipanteRepository.class);
    CoactivaParticipante p = mock(CoactivaParticipante.class);
    when(p.getIdentificacion()).thenReturn("0999999999");
    when(p.getExpedienteId()).thenReturn(expCedula);
    when(participantes.findByTenantIdAndIdentificacionInAndDeletedAtIsNull(eq(tenant), anyCollection())).thenReturn(List.of(p));
    when(sugerencias.buscar(eq(tenant), anyCollection()))
        .thenReturn(Map.of(new Pedido("PORTOVIEJO", LocalDate.of(2026, 1, 9)), List.of(new Candidato(expFecha, CoactivaOficioExpediente.POR_FECHA_IA))));
    service =
        new CoactivaOficioImportService(
            mock(AuthorizationService.class), oficios, vinculos, lineas, oficinas, expedientes, participantes, sugerencias,
            "America/Guayaquil");
  }

  private static CoactivaOficina oficina(String codigo, String nombre) {
    CoactivaOficina o = mock(CoactivaOficina.class);
    when(o.getCodigo()).thenReturn(codigo);
    when(o.getNombre()).thenReturn(nombre);
    return o;
  }

  static Fila fila(String pestana, int n, String numero, String proceso, LocalDate providencia, String sucursal, String cedula) {
    return new Fila(
        pestana, n, numero, CoactivaOficioNumero.leer(numero).orElseThrow(), proceso, CoactivaOficioExcel.juicios(proceso),
        providencia, null, "RETENCION", sucursal, "MANABI", null, null, null, null, null,
        cedula == null ? null : "PERSONA DE PRUEBA", cedula, null, null, new ArrayList<>(), false);
  }

  private CoactivaOficioExcel.Lectura lectura() {
    List<Fila> filas =
        List.of(
            fila("SB 2026", 3, "0001-2026-MXBM-SB-BANECUADOR B.P.", null, LocalDate.of(2026, 1, 9), "PORTOVIEJO", null),
            fila("SB 2026", 4, "0002-2026-MXBM-SB-BANECUADOR B.P.", null, LocalDate.of(2026, 1, 13), "GUAYAQUIL 2", null),
            fila("SB 2026", 5, "0003-2026-MXBM-SB-BANECUADOR B.P.", null, null, "CHONE-EL CARMEN", null),
            fila("SB 2026", 6, "0004-2026-MXBM-SB-BANECUADOR B.P.", null, null, "LA CONCORDIA", null),
            fila("LEVANTAMIENTO SEPS Y SB", 3, "0001-2026-MXBM-LEV-BANECUADOR B.P.", "099-2099-00002", null, "PORTOVIEJO", null),
            fila("LEVANTAMIENTO SEPS Y SB", 4, "0002-2026-MXBM-LEV-BANECUADOR B.P.", null, null, "EL CARMEN", "0999999999"),
            fila("LEVANTAMIENTO SEPS Y SB", 5, "0003-2026-MXBM-LEV-BANECUADOR B.P.", "099-2099-00004", null, "PORTOVIEJO", null));
    Map<String, String> tipos = new HashMap<>(Map.of("SB 2026", "SB", "LEVANTAMIENTO SEPS Y SB", "LEV"));
    return new CoactivaOficioExcel.Lectura(CoactivaOficioExcel.agrupar(filas, tipos), List.of(), List.of());
  }

  @Test
  void agenciaDeLaSucursal() {
    Map<String, String> cat = Map.of("PORTOVIEJO", "PORTOVIEJO", "CHONE", "CHONE", "GUAYAQUIL", "GUAYAQUIL", "EL CARMEN", "EL_CARMEN");
    assertEquals("GUAYAQUIL", CoactivaOficioImportService.oficina("Guayaquil 2", cat));
    assertEquals("CHONE", CoactivaOficioImportService.oficina("CHONE-EL CARMEN", cat));
    assertEquals("EL_CARMEN", CoactivaOficioImportService.oficina("el carmen", cat));
    assertNull(CoactivaOficioImportService.oficina("LA CONCORDIA", cat));
  }

  @Test
  void simularNoGuardaYElReporteNoLlevaNombresNiCedulas() throws Exception {
    CoactivaOficioImportService.Reporte r = service.importar(tenant, usuario, lectura(), true);
    verify(oficios, never()).save(any());
    verify(vinculos, never()).saveAll(any());
    assertTrue(r.simulado());
    assertEquals(7, r.oficios());
    assertEquals(1, r.vinculados());
    assertEquals(2, r.sugeridos()); // por fecha (IA) y por cédula
    assertEquals(List.of("LA CONCORDIA"), r.sucursalesSinAgencia());
    assertEquals(List.of("099-2099-00004"), r.juiciosNoEncontrados());
    String json = new ObjectMapper().findAndRegisterModules().writeValueAsString(r);
    assertFalse(json.contains("0999999999"));
    assertFalse(json.contains("PERSONA DE PRUEBA"));
  }

  @Test
  void importarGuardaOficiosVinculosYSugerencias() {
    when(oficios.findByTenantIdAndOrigenAndClaveImportacionIn(eq(tenant), eq(CoactivaOficio.IMPORTADO), anyCollection()))
        .thenReturn(List.of());
    CoactivaOficioImportService.Reporte r = service.importar(tenant, usuario, lectura(), false);
    assertEquals(7, r.nuevos());
    ArgumentCaptor<CoactivaOficio> guardados = ArgumentCaptor.forClass(CoactivaOficio.class);
    verify(oficios, org.mockito.Mockito.times(7)).save(guardados.capture());
    Map<String, CoactivaOficio> porNumero = new HashMap<>();
    guardados.getAllValues().forEach(o -> porNumero.put(o.getNumeroNormalizado(), o));
    assertEquals("GUAYAQUIL", porNumero.get("0002-2026-MXBM-SB-BANECUADOR B.P.").getOficinaCodigo());
    assertEquals("CHONE", porNumero.get("0003-2026-MXBM-SB-BANECUADOR B.P.").getOficinaCodigo());
    CoactivaOficio sinAgencia = porNumero.get("0004-2026-MXBM-SB-BANECUADOR B.P.");
    assertNull(sinAgencia.getOficinaCodigo());
    assertTrue(sinAgencia.isRevision());
    assertEquals(CoactivaOficio.IMPORTADO, sinAgencia.getOrigen());
    assertEquals("SB 2026|0004-2026-MXBM-SB-BANECUADOR B.P.|LA CONCORDIA|1", sinAgencia.getClaveImportacion());

    @SuppressWarnings("unchecked")
    ArgumentCaptor<List<CoactivaOficioExpediente>> v = ArgumentCaptor.forClass(List.class);
    verify(vinculos).saveAll(v.capture());
    List<CoactivaOficioExpediente> lista = v.getValue();
    assertEquals(3, lista.size());
    CoactivaOficioExpediente porJuicio = lista.stream().filter(x -> x.getExpedienteId().equals(expJuicio)).findFirst().orElseThrow();
    assertEquals(CoactivaOficioExpediente.VINCULADO, porJuicio.getEstado());
    assertEquals(usuario, porJuicio.getConfirmadoPor());
    CoactivaOficioExpediente porFecha = lista.stream().filter(x -> x.getExpedienteId().equals(expFecha)).findFirst().orElseThrow();
    assertEquals(CoactivaOficioExpediente.SUGERIDO, porFecha.getEstado());
    assertEquals(CoactivaOficioExpediente.POR_FECHA_IA, porFecha.getMotivo());
    CoactivaOficioExpediente porCedula = lista.stream().filter(x -> x.getExpedienteId().equals(expCedula)).findFirst().orElseThrow();
    assertEquals(CoactivaOficioExpediente.POR_CEDULA, porCedula.getMotivo());
  }

  @Test
  void reimportarNoPisaLoEditadoEnLexia() {
    CoactivaOficioExcel.Lectura l = lectura();
    CoactivaOficioExcel.Oficio primero = l.oficios().get(0);
    CoactivaOficio editado = CoactivaOficio.create(tenant, primero.numero(), primero.numeroLiteral(), CoactivaOficio.IMPORTADO, usuario);
    editado.datosImportados(primero, "PORTOVIEJO", primero.clave());
    editado.editar("TRAMITE-LEXIA", LocalDate.of(2026, 2, 1), null, null, usuario);
    CoactivaOficioExcel.Oficio segundo = l.oficios().get(1);
    CoactivaOficio sinEditar = CoactivaOficio.create(tenant, segundo.numero(), segundo.numeroLiteral(), CoactivaOficio.IMPORTADO, usuario);
    sinEditar.datosImportados(segundo, null, segundo.clave());
    when(oficios.findByTenantIdAndOrigenAndClaveImportacionIn(eq(tenant), eq(CoactivaOficio.IMPORTADO), anyCollection()))
        .thenReturn(List.of(editado, sinEditar));

    CoactivaOficioImportService.Reporte r = service.importar(tenant, usuario, l, false);
    assertEquals(1, r.conservados());
    assertEquals(1, r.actualizados());
    assertEquals(5, r.nuevos());
    assertEquals("TRAMITE-LEXIA", editado.getNroTramite());
    assertEquals("GUAYAQUIL", sinEditar.getOficinaCodigo());
    verify(lineas).deleteByTenantIdAndOficioId(tenant, sinEditar.getId());
    verify(lineas, never()).deleteByTenantIdAndOficioId(tenant, editado.getId());
  }

  @Test
  void archivoValidado() {
    assertThrows(ApiException.class, () -> CoactivaOficioImportService.leerArchivo(null));
    assertThrows(
        ApiException.class,
        () -> CoactivaOficioImportService.leerArchivo(new MockMultipartFile("file", "matriz.csv", "text/csv", "a,b".getBytes())));
    // Extensión .xlsx pero no es un ZIP: rechazado por la firma.
    ApiException firma =
        assertThrows(
            ApiException.class,
            () -> CoactivaOficioImportService.leerArchivo(
                new MockMultipartFile("file", "matriz.xlsx", "application/octet-stream", "<html>".getBytes())));
    assertEquals(400, firma.getStatus().value());
  }
}
