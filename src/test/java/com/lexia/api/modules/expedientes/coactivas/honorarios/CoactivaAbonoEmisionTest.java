package com.lexia.api.modules.expedientes.coactivas.honorarios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaDocumentoDraftRepository;
import com.lexia.api.modules.expedientes.coactivas.archivos.CoactivaArchivoRepository;
import com.lexia.api.modules.expedientes.coactivas.archivos.CoactivaArchivoStorage;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegadoRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteService;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoDtos.AbonoItem;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaHonorariosService.Tasas;
import com.lexia.api.modules.identity.AuthorizationService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** $332,00 al 15 % + IVA 15 % = 57,27; con IVA 12 % = 55,78. Solo el abono emitido queda fijo. */
class CoactivaAbonoEmisionTest {

  private final UUID tenant = UUID.randomUUID();
  private final UUID usuario = UUID.randomUUID();
  private final UUID expedienteId = UUID.randomUUID();

  private final CoactivaAbonoRepository abonos = mock(CoactivaAbonoRepository.class);
  private final CoactivaHonorariosService honorarios = mock(CoactivaHonorariosService.class);
  private final CoactivaExpedienteService expedientes = mock(CoactivaExpedienteService.class);
  private final CoactivaDocumentoDraftRepository borradores = mock(CoactivaDocumentoDraftRepository.class);
  private final CoactivaExpediente expediente = mock(CoactivaExpediente.class);
  private final CoactivaAbono abono =
      CoactivaAbono.registrar(
          tenant, expedienteId, bd("332.00"), LocalDate.of(2026, 12, 14), "1898517328",
          bd("15.00"), bd("15.00"), bd("49.80"), bd("7.47"), bd("57.27"), usuario);
  private final CoactivaAbonoService service =
      new CoactivaAbonoService(
          abonos,
          honorarios,
          expedientes,
          mock(AuthorizationService.class),
          mock(CoactivaAbonoAnexoRepository.class),
          mock(CoactivaArchivoRepository.class),
          mock(CoactivaArchivoStorage.class),
          mock(CoactivaDelegadoRepository.class),
          borradores);

  @BeforeEach
  void preparar() {
    AuthContext.set(new AuthPrincipal(usuario, null, tenant, null));
    when(expediente.getId()).thenReturn(expedienteId);
    when(expediente.getTenantId()).thenReturn(tenant);
    when(expedientes.require(tenant, expedienteId)).thenReturn(expediente);
    when(abonos.findByTenantIdAndExpedienteIdAndDeletedAtIsNullOrderByFechaAscCreadoAtAsc(tenant, expedienteId))
        .thenReturn(List.of(abono));
    when(abonos.findByIdAndTenantIdAndExpedienteIdAndDeletedAtIsNull(abono.getId(), tenant, expedienteId))
        .thenReturn(Optional.of(abono));
    // En Administración el IVA pasó de 15 % a 12 %.
    when(honorarios.tasasDelegadoHoy(eq(tenant), any())).thenReturn(new Tasas(bd("15.00"), bd("12.00")));
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  @Test
  void elAbonoPendienteSigueLaTasaDeHoySinTocarLoGuardado() {
    AbonoItem item = service.listar(expedienteId).abonos().get(0);

    assertFalse(item.emitido());
    assertEquals(abono.getId(), item.id());
    assertEquals(bd("12.00"), item.tasaIva());
    assertEquals(bd("49.80"), item.honorariosBase());
    assertEquals(bd("5.98"), item.honorariosIva());
    assertEquals(bd("55.78"), item.honorariosTotal());
    assertEquals(bd("55.78"), service.resumenHonorarios(expedienteId).honorarios());
    assertEquals(bd("57.27"), abono.getHonorariosTotal());
    verify(abonos, never()).save(any());
  }

  @Test
  void elAbonoEmitidoConservaSusValores() {
    when(borradores.abonosEmitidos(tenant, expedienteId)).thenReturn(Map.of(abono.getId(), Set.of(abono.getId())));

    AbonoItem item = service.listar(expedienteId).abonos().get(0);

    assertTrue(item.emitido());
    assertEquals(bd("57.27"), item.honorariosTotal());
    assertEquals(bd("57.27"), service.resumenHonorarios(expedienteId).honorarios());
  }

  @Test
  void emitirFijaLosValoresDeHoy() {
    service.fijarAlEmitir(expediente, Set.of(abono.getId()));

    assertEquals(bd("12.00"), abono.getTasaIva());
    assertEquals(bd("55.78"), abono.getHonorariosTotal());
    verify(abonos).save(abono);
  }

  @Test
  void volverAEmitirNoCambiaLosValores() {
    when(borradores.abonosEmitidos(tenant, expedienteId)).thenReturn(Map.of(abono.getId(), Set.of(abono.getId())));

    service.fijarAlEmitir(expediente, Set.of(abono.getId()));

    assertEquals(bd("57.27"), abono.getHonorariosTotal());
    verify(abonos, never()).save(any());
  }

  @Test
  void unAbonoEmitidoSoloAdmiteLosMismosAbonosDeSuProvidencia() {
    UUID a = abono.getId();
    UUID b = UUID.randomUUID();
    UUID pendiente = UUID.randomUUID();
    Set<UUID> juntos = Set.of(a, b);
    when(borradores.abonosEmitidos(tenant, expedienteId)).thenReturn(Map.of(a, juntos, b, juntos));

    service.validarSeleccion(expediente, juntos);
    service.validarSeleccion(expediente, Set.of(pendiente));

    for (Set<UUID> mezcla : List.of(Set.of(a), Set.of(a, pendiente), Set.of(a, b, pendiente))) {
      ApiException error =
          assertThrows(ApiException.class, () -> service.validarSeleccion(expediente, mezcla));
      assertEquals("ABONO_YA_EMITIDO", error.getCode());
    }
  }

  private static BigDecimal bd(String valor) {
    return new BigDecimal(valor);
  }
}
