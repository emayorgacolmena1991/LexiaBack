package com.lexia.api.modules.expedientes.coactivas.oficios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficinaRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipanteRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.identity.TenantParameter;
import com.lexia.api.modules.identity.TenantParameterRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Numeración con siglas del tenant, vínculos en lote solo con expedientes del tenant. */
class CoactivaOficioServiceTest {

  private final UUID tenant = UUID.randomUUID();
  private final UUID usuario = UUID.randomUUID();

  private CoactivaOficioRepository oficios;
  private CoactivaOficioExpedienteRepository vinculos;
  private CoactivaExpedienteRepository expedientes;
  private TenantParameterRepository parametros;
  private CoactivaOficioService service;

  @BeforeEach
  void preparar() {
    oficios = mock(CoactivaOficioRepository.class);
    vinculos = mock(CoactivaOficioExpedienteRepository.class);
    expedientes = mock(CoactivaExpedienteRepository.class);
    parametros = mock(TenantParameterRepository.class);
    service =
        new CoactivaOficioService(
            mock(AuthorizationService.class), oficios, vinculos, mock(CoactivaOficioEmbargoRepository.class), expedientes,
            mock(CoactivaOficinaRepository.class), parametros, mock(CoactivaParticipanteRepository.class),
            mock(CoactivaOficioSugerencias.class), "America/Guayaquil");
    AuthContext.set(new AuthPrincipal(usuario, null, tenant, null));
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  private void parametro(String clave, String valor) {
    TenantParameter p = mock(TenantParameter.class);
    when(p.getParamValue()).thenReturn(valor);
    when(parametros.findByTenantIdAndParamKey(tenant, clave)).thenReturn(Optional.of(p));
  }

  @Test
  void siguienteUsaLasSiglasDelTenantYElMayorNumero() {
    parametro(CoactivaOficioService.PARAM_SIGLAS, "ABCD");
    parametro(CoactivaOficioService.PARAM_ENTIDAD, "BANCO X");
    when(oficios.maximoSecuencial(tenant, "SEPS", 2026)).thenReturn(39);
    when(oficios.ultimoReservado(tenant, "SEPS", 2026)).thenReturn(12);
    var s = service.siguiente("seps", 2026);
    verify(oficios, never()).ultimoReservado(any(), any(), anyInt());
    assertEquals(40, s.secuencial());
    assertEquals("0040-2026-ABCD-SEPS-BANCO X", s.numero());
  }

  @Test
  void sinSiglasConfiguradasNoNumera() {
    when(parametros.findByTenantIdAndParamKey(eq(tenant), any())).thenReturn(Optional.empty());
    ApiException ex = assertThrows(ApiException.class, () -> service.siguiente("SB", 2026));
    assertEquals(409, ex.getStatus().value());
    verify(oficios, never()).reservar(any(), any(), anyInt(), anyInt());
  }

  /**
   * La reserva arranca del mayor número ya importado (o emitido) del tipo y año: el repositorio lo
   * recibe como mínimo y la sentencia de reserva nunca vuelve atrás.
   */
  @Test
  void crearReservaDesdeElMayorImportado() {
    parametro(CoactivaOficioService.PARAM_SIGLAS, "MXBM");
    parametro(CoactivaOficioService.PARAM_ENTIDAD, "BANECUADOR B.P.");
    when(oficios.maximoSecuencial(tenant, "SB", 2026)).thenReturn(39);
    when(oficios.reservar(tenant, "SB", 2026, 39)).thenReturn(40);
    var creado = service.crear(new CoactivaOficioDtos.CrearOficio("SB", 2026, null, "RETENCIÓN", null, null, null, null));
    verify(oficios).reservar(tenant, "SB", 2026, 39);
    assertEquals("0040-2026-MXBM-SB-BANECUADOR B.P.", creado.numero());
    assertEquals("LEXIA", creado.origen());
  }

  @Test
  void sinOficiosElContadorVuelveACero() {
    parametro(CoactivaOficioService.PARAM_SIGLAS, "MXBM");
    parametro(CoactivaOficioService.PARAM_ENTIDAD, "BANECUADOR B.P.");
    when(oficios.maximoSecuencial(tenant, "EMB", 2026)).thenReturn(null);
    var s = service.siguiente("EMB", 2026);
    assertEquals(1, s.secuencial());
    assertEquals("0001-2026-MXBM-EMB-BANECUADOR B.P.", s.numero());
  }

  @Test
  void siSoloHayImportadosElMinimoEsCero() {
    parametro(CoactivaOficioService.PARAM_SIGLAS, "MXBM");
    parametro(CoactivaOficioService.PARAM_ENTIDAD, "BANECUADOR B.P.");
    when(oficios.maximoSecuencial(tenant, "EMB", 2027)).thenReturn(null);
    when(oficios.reservar(tenant, "EMB", 2027, 0)).thenReturn(1);
    var creado = service.crear(new CoactivaOficioDtos.CrearOficio("EMB", 2027, null, "EMBARGO", null, null, null, null));
    assertEquals("0001-2027-MXBM-EMB-BANECUADOR B.P.", creado.numero());
  }

  @Test
  void tipoInvalido() {
    assertThrows(ApiException.class, () -> service.siguiente("XYZ", 2026));
    assertEquals(CoactivaOficio.TRANSITO, CoactivaOficioService.tipos("transito"));
  }

  @Test
  void vincularExpedienteDeOtroTenantDa404() {
    CoactivaOficio oficio =
        CoactivaOficio.create(tenant, new CoactivaOficioNumero(1, 2026, "MXBM", "SB", "BANECUADOR B.P."), null, CoactivaOficio.IMPORTADO, null);
    when(oficios.findByIdAndTenantIdAndDeletedAtIsNull(oficio.getId(), tenant)).thenReturn(Optional.of(oficio));
    UUID mio = UUID.randomUUID();
    UUID ajeno = UUID.randomUUID();
    CoactivaExpediente e = mock(CoactivaExpediente.class);
    when(e.getId()).thenReturn(mio);
    // El repositorio filtra por tenant: el ajeno no vuelve.
    when(expedientes.findByTenantIdAndIdInAndDeletedAtIsNull(eq(tenant), anyCollection())).thenReturn(List.of(e));
    ApiException ex = assertThrows(ApiException.class, () -> service.vincular(oficio.getId(), List.of(mio, ajeno)));
    assertEquals(404, ex.getStatus().value());
    verify(vinculos, never()).saveAll(any());
  }

  @Test
  void oficioDeOtroTenantDa404() {
    UUID id = UUID.randomUUID();
    when(oficios.findByIdAndTenantIdAndDeletedAtIsNull(id, tenant)).thenReturn(Optional.empty());
    ApiException ex =
        assertThrows(ApiException.class, () -> service.editar(id, new CoactivaOficioDtos.EditarOficio("1", null, null, null)));
    assertEquals(404, ex.getStatus().value());
  }
}
