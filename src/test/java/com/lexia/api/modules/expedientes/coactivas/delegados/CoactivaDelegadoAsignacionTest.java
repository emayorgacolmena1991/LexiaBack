package com.lexia.api.modules.expedientes.coactivas.delegados;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegadoDtos.DelegadoRequest;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.tenancy.TenantParameterService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

/** Cambiar las agencias de un delegado conserva la historia (V131): se cierra, no se borra. */
class CoactivaDelegadoAsignacionTest {

  private static final String ZONA = "America/Guayaquil";

  private final UUID tenant = UUID.randomUUID();
  private final UUID usuario = UUID.randomUUID();
  private final LocalDate hoy = LocalDate.now(ZoneId.of(ZONA));
  private final LocalDate antes = LocalDate.of(2025, 3, 1);

  private CoactivaDelegadoRepository delegados;
  private CoactivaDelegadoOficinaRepository asignaciones;
  private CoactivaDelegadoService service;
  private CoactivaDelegado delegado;

  @BeforeEach
  void preparar() {
    delegados = mock(CoactivaDelegadoRepository.class);
    asignaciones = mock(CoactivaDelegadoOficinaRepository.class);
    CoactivaOficinaRepository oficinas = mock(CoactivaOficinaRepository.class);
    when(oficinas.findByTenantIdAndCodigo(eq(tenant), anyString()))
        .thenReturn(Optional.of(mock(CoactivaOficina.class)));
    delegado = CoactivaDelegado.create(tenant, "Delegado Daule", usuario);
    when(delegados.findByIdAndTenantIdAndDeletedAtIsNull(delegado.getId(), tenant)).thenReturn(Optional.of(delegado));
    service =
        new CoactivaDelegadoService(
            delegados, asignaciones, oficinas, mock(AuthorizationService.class), mock(TenantParameterService.class), ZONA);
    AuthContext.set(new AuthPrincipal(usuario, null, tenant, null));
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  @Test
  void quitarUnaAgenciaLaCierraAyerYLaNuevaSeAbreHoy() {
    CoactivaDelegadoOficina daule = asignacion("DAULE", antes);
    CoactivaDelegadoOficina balzar = asignacion("BALZAR", antes);
    CoactivaDelegadoOficina chone = asignacion("CHONE", hoy); // abierta hoy por error
    when(asignaciones.findByTenantIdAndDelegadoIdAndVigenteHastaIsNull(tenant, delegado.getId()))
        .thenReturn(new ArrayList<>(List.of(daule, balzar, chone)));

    service.actualizarDelegado(delegado.getId(), request(List.of("DAULE", "PEDRO_CARBO")));

    assertNull(daule.getVigenteHasta(), "la que sigue no se toca");
    assertEquals(hoy.minusDays(1), balzar.getVigenteHasta(), "la que se quita se cierra ayer");
    verify(asignaciones).delete(chone); // nunca llegó a regir
    verify(asignaciones, never()).delete(daule);
    verify(asignaciones, never()).delete(balzar);

    ArgumentCaptor<CoactivaDelegadoOficina> guardadas = ArgumentCaptor.forClass(CoactivaDelegadoOficina.class);
    verify(asignaciones, org.mockito.Mockito.atLeastOnce()).save(guardadas.capture());
    List<CoactivaDelegadoOficina> nuevas =
        guardadas.getAllValues().stream().filter(CoactivaDelegadoOficina::isNew).toList();
    assertEquals(1, nuevas.size());
    assertEquals("PEDRO_CARBO", nuevas.get(0).getOficinaCodigo());
    assertEquals(hoy, nuevas.get(0).getVigenteDesde());
  }

  @Test
  void eliminarDelegadoCierraSusAgenciasSinBorrarlas() {
    CoactivaDelegadoOficina daule = asignacion("DAULE", antes);
    when(asignaciones.findByTenantIdAndDelegadoIdAndVigenteHastaIsNull(tenant, delegado.getId()))
        .thenReturn(List.of(daule));

    service.eliminarDelegado(delegado.getId());

    assertEquals(hoy.minusDays(1), daule.getVigenteHasta());
    verify(asignaciones, never()).delete(any(CoactivaDelegadoOficina.class));
  }

  @Test
  void elDelegadoDeUnaAgenciaSeBuscaEnLaFechaPedida() {
    LocalDate noviembre = LocalDate.of(2026, 11, 30);
    when(asignaciones.findVigentes(tenant, "BALZAR", noviembre)).thenReturn(List.of(asignacion("BALZAR", antes)));
    when(delegados.findByTenantIdAndIdIn(eq(tenant), any())).thenReturn(List.of(delegado));

    assertTrue(service.resolverUnico(tenant, "BALZAR", noviembre).isPresent());
    verify(asignaciones).findVigentes(tenant, "BALZAR", noviembre);
  }

  @Test
  void vigenciaIncluyeAmbosExtremos() {
    CoactivaDelegadoOficina row = asignacion("DAULE", antes);
    row.cerrar(LocalDate.of(2026, 12, 4));
    assertTrue(row.vigenteEn(antes));
    assertTrue(row.vigenteEn(LocalDate.of(2026, 12, 4)));
    assertTrue(!row.vigenteEn(LocalDate.of(2026, 12, 5)));
    assertTrue(!row.vigenteEn(antes.minusDays(1)));
  }

  private CoactivaDelegadoOficina asignacion(String oficina, LocalDate desde) {
    CoactivaDelegadoOficina row = CoactivaDelegadoOficina.create(tenant, delegado.getId(), oficina, desde, usuario);
    row.marcarPersistido();
    return row;
  }

  private static DelegadoRequest request(List<String> oficinas) {
    return new DelegadoRequest("Delegado Daule", null, null, null, null, null, null, null, true, oficinas);
  }
}
