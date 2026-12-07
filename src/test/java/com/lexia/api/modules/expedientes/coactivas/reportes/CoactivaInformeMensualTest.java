package com.lexia.api.modules.expedientes.coactivas.reportes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficina;
import com.lexia.api.modules.expedientes.coactivas.reportes.CoactivaMatrizExcel.Fila;
import com.lexia.api.modules.identity.AppUserRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Informe del mes: uno por mes, oficina por oficina, con foto; entregado no cambia. */
class CoactivaInformeMensualTest {

  private static final YearMonth NOV = YearMonth.of(2026, 11);

  private final UUID tenant = UUID.randomUUID();
  private final UUID usuario = UUID.randomUUID();

  private CoactivaInformeMensualRepository informes;
  private CoactivaInformeOficinaRepository oficinas;
  private CoactivaMatrizService matriz;
  private CoactivaInformeMensualService service;
  private final List<CoactivaInformeOficina> guardadas = new ArrayList<>();

  static Fila fila(String juicio, String cliente, String etapa) {
    return new Fila(
        "0760000101", "ZONAL 4", "Manta", "MANTA 1", cliente, "DELEGADO", "ESTUDIO", juicio, etapa,
        LocalDate.of(2026, 11, 20), null, null, true, "Obs.", null, null, LocalDate.of(2026, 1, 5), "15/13/2026",
        null, 12, Set.of(CoactivaMatrizExcel.COL_AUTO_PAGO, CoactivaMatrizExcel.COL_CUOTAS_CONVENIO));
  }

  @BeforeEach
  void preparar() {
    informes = mock(CoactivaInformeMensualRepository.class);
    oficinas = mock(CoactivaInformeOficinaRepository.class);
    matriz = mock(CoactivaMatrizService.class);
    when(matriz.periodo(any(YearMonth.class))).thenAnswer(i -> i.getArgument(0));
    CoactivaOficina manta = mock(CoactivaOficina.class);
    when(manta.getNombre()).thenReturn("Manta");
    Map<String, CoactivaOficina> catalogo = new LinkedHashMap<>();
    catalogo.put("MANTA", manta);
    when(matriz.oficinasDe(tenant)).thenReturn(catalogo);
    when(informes.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));
    when(oficinas.saveAndFlush(any()))
        .thenAnswer(
            i -> {
              CoactivaInformeOficina o = i.getArgument(0);
              if (!guardadas.contains(o)) guardadas.add(o);
              return o;
            });
    when(oficinas.findByTenantIdAndInformeId(eq(tenant), any())).thenAnswer(i -> List.copyOf(guardadas));
    when(oficinas.findByTenantIdAndInformeIdAndOficinaCodigo(eq(tenant), any(), anyString()))
        .thenAnswer(i -> guardadas.stream().filter(o -> o.getOficinaCodigo().equals(i.getArgument(2))).findFirst());
    service =
        new CoactivaInformeMensualService(
            mock(AuthorizationService.class), informes, oficinas, matriz, mock(AppUserRepository.class));
    AuthContext.set(new AuthPrincipal(usuario, null, tenant, null));
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  private CoactivaInformeMensual informe() {
    CoactivaInformeMensual i = CoactivaInformeMensual.create(tenant, NOV, usuario);
    when(informes.findByIdAndTenantId(i.getId(), tenant)).thenReturn(Optional.of(i));
    return i;
  }

  @Test
  void sinInformeElMesSaleVacioYSoloSeCreaUnaVez() {
    when(informes.findByTenantIdAndPeriodo(tenant, "2026-11")).thenReturn(Optional.empty());
    assertNull(service.delMes(NOV).informe());

    var creado = service.crear(new CoactivaInformeMensualService.CrearInforme(NOV));
    assertEquals("2026-11", creado.periodo());
    assertEquals(CoactivaInformeMensual.BORRADOR, creado.estado());
    assertTrue(creado.oficinas().isEmpty());

    when(informes.findByTenantIdAndPeriodo(tenant, "2026-11"))
        .thenReturn(Optional.of(CoactivaInformeMensual.create(tenant, NOV, usuario)));
    ApiException dup = assertThrows(ApiException.class, () -> service.crear(new CoactivaInformeMensualService.CrearInforme(NOV)));
    assertEquals(409, dup.getStatus().value());
  }

  @Test
  void agregarGuardaLaFotoYActualizarLaReemplaza() {
    CoactivaInformeMensual informe = informe();
    when(matriz.filasParaInforme(tenant, "MANTA", NOV))
        .thenReturn(List.of(fila("076-1", "LUIS", "CITACIÓN"), fila("076-2", "ANA", null)));

    var item = service.guardarOficina(informe.getId(), "manta");
    assertEquals(1, item.oficinas().size());
    assertEquals("Manta", item.oficinas().get(0).nombre());
    assertEquals(2, item.oficinas().get(0).total());
    assertEquals(1, item.oficinas().get(0).sinEtapa());
    assertEquals(2, CoactivaInformeFoto.leer(guardadas.get(0).getFilas()).size());

    when(matriz.filasParaInforme(tenant, "MANTA", NOV)).thenReturn(List.of(fila("076-1", "LUIS", "CITACIÓN")));
    item = service.guardarOficina(informe.getId(), "MANTA");
    assertEquals(1, guardadas.size(), "actualizar no duplica la oficina");
    assertEquals(1, item.oficinas().get(0).total());
    assertEquals(0, item.oficinas().get(0).sinEtapa());
  }

  @Test
  void entregadoNoSeTocaYNoSeEntregaVacio() {
    CoactivaInformeMensual informe = informe();
    ApiException vacio = assertThrows(ApiException.class, () -> service.entregar(informe.getId()));
    assertEquals(400, vacio.getStatus().value());

    when(matriz.filasParaInforme(tenant, "MANTA", NOV)).thenReturn(List.of(fila("076-1", "LUIS", "CITACIÓN")));
    service.guardarOficina(informe.getId(), "MANTA");
    var entregado = service.entregar(informe.getId());
    assertEquals(CoactivaInformeMensual.ENTREGADO, entregado.estado());

    assertEquals(409, assertThrows(ApiException.class, () -> service.guardarOficina(informe.getId(), "MANTA")).getStatus().value());
    assertEquals(409, assertThrows(ApiException.class, () -> service.quitarOficina(informe.getId(), "MANTA")).getStatus().value());
    assertEquals(409, assertThrows(ApiException.class, () -> service.entregar(informe.getId())).getStatus().value());
  }

  @Test
  void quitarBorraLaOficina() {
    CoactivaInformeMensual informe = informe();
    when(matriz.filasParaInforme(tenant, "MANTA", NOV)).thenReturn(List.of(fila("076-1", "LUIS", "CITACIÓN")));
    service.guardarOficina(informe.getId(), "MANTA");
    CoactivaInformeOficina manta = guardadas.get(0);

    service.quitarOficina(informe.getId(), "manta");
    verify(oficinas).delete(manta);
    assertThrows(ApiException.class, () -> service.quitarOficina(informe.getId(), "CHONE"));
    verify(oficinas, never()).delete(org.mockito.ArgumentMatchers.<CoactivaInformeOficina>argThat(o -> o != manta));
  }

  @Test
  void laFotoConservaTiposYMarcasDeIa() {
    Fila original = fila("076-1", "MOREIRA PÁRRAGA LUIS", null);
    Fila leida = CoactivaInformeFoto.leer(CoactivaInformeFoto.escribir(List.of(original))).get(0);
    assertEquals(original, leida);
    assertEquals(LocalDate.class, leida.autoPago().getClass());
    assertEquals(String.class, leida.fechaConvenio().getClass(), "el texto que no se pudo leer sigue siendo texto");
    assertEquals(Integer.class, leida.cuotasConvenio().getClass());
  }

  @Test
  void nombreDelArchivoSegunLaVista() {
    assertEquals("INFORME_MENSUAL", CoactivaMatrizService.prefijoVista(null));
    assertEquals("INFORME_ETAPAS", CoactivaMatrizService.prefijoVista("etapas"));
    assertEquals("INFORME_MI_VISTA", CoactivaMatrizService.prefijoVista("Mi vista"));
    assertEquals("INFORME_ETAPAS_2026-11.xlsx",
        CoactivaMatrizService.nombreArchivo(CoactivaMatrizService.prefijoVista("ETAPAS"), null, NOV));
  }

  @Test
  void buscarEnLaFotoSinTildesNiMayusculas() {
    List<Fila> filas = List.of(fila("076-2024-00001", "MOREIRA PÁRRAGA LUIS", null), fila("076-2024-00002", "ANA", null));
    assertEquals(1, CoactivaMatrizService.buscar(filas, "parraga").size());
    assertEquals(1, CoactivaMatrizService.buscar(filas, "00002").size());
    assertEquals(2, CoactivaMatrizService.buscar(filas, "  ").size());
  }
}
