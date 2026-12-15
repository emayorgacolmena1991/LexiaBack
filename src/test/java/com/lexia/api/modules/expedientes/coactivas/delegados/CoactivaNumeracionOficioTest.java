package com.lexia.api.modules.expedientes.coactivas.delegados;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegadoDtos.NumeracionOficioItem;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegadoDtos.NumeracionOficioRequest;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioService;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.tenancy.TenantParameterService;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CoactivaNumeracionOficioTest {

  private static final String ZONA = "America/Guayaquil";

  private final UUID tenant = UUID.randomUUID();
  private final UUID otroTenant = UUID.randomUUID();
  private final UUID usuario = UUID.randomUUID();

  private TenantParameterService parametros;
  private CoactivaDelegadoService service;

  @BeforeEach
  void preparar() {
    parametros = mock(TenantParameterService.class);
    when(parametros.getValue(eq(tenant), anyString(), isNull())).thenReturn(null);
    service =
        new CoactivaDelegadoService(
            mock(CoactivaDelegadoRepository.class),
            mock(CoactivaDelegadoOficinaRepository.class),
            mock(CoactivaOficinaRepository.class),
            mock(AuthorizationService.class),
            parametros,
            ZONA);
    AuthContext.set(new AuthPrincipal(usuario, null, tenant, null));
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  @Test
  void guardarNormalizaYReemplazaLasDelTenant() {
    NumeracionOficioItem item = service.guardarNumeracionOficio(new NumeracionOficioRequest("mxbm", "banecuador b.p."));

    assertEquals("MXBM", item.siglas());
    assertEquals("BANECUADOR B.P.", item.entidad());
    verify(parametros).setValue(tenant, CoactivaOficioService.PARAM_SIGLAS, "MXBM");
    verify(parametros).setValue(tenant, CoactivaOficioService.PARAM_ENTIDAD, "BANECUADOR B.P.");
    verify(parametros, never()).setValue(eq(otroTenant), any(), any());
  }

  @Test
  void leerDevuelveNullSiNoHayParametros() {
    NumeracionOficioItem item = service.numeracionOficio();

    assertNull(item.siglas());
    assertNull(item.entidad());
    verify(parametros, never()).setValue(any(), any(), any());
  }

  @Test
  void siglasConGuionNoSeGuardan() {
    for (String siglas : new String[] {"MXBM-SB", "M", "MX BM", "MÉXICO"}) {
      ApiException ex =
          assertThrows(ApiException.class, () -> service.guardarNumeracionOficio(new NumeracionOficioRequest(siglas, "BANECUADOR B.P.")));
      assertEquals(400, ex.getStatus().value(), siglas);
    }
    verify(parametros, never()).setValue(any(), any(), any());
  }

  @Test
  void entidadEnBlancoNoSeGuarda() {
    ApiException ex =
        assertThrows(ApiException.class, () -> service.guardarNumeracionOficio(new NumeracionOficioRequest("MXBM", "   ")));
    assertEquals(400, ex.getStatus().value());
    verify(parametros, never()).setValue(any(), any(), any());
  }

  @Test
  void segundoGuardadoUsaSetValue() {
    service.guardarNumeracionOficio(new NumeracionOficioRequest("ABCD", "BANCO X"));
    service.guardarNumeracionOficio(new NumeracionOficioRequest("MXBM", "BANECUADOR B.P."));

    verify(parametros).setValue(tenant, CoactivaOficioService.PARAM_SIGLAS, "ABCD");
    verify(parametros).setValue(tenant, CoactivaOficioService.PARAM_SIGLAS, "MXBM");
    verify(parametros).setValue(tenant, CoactivaOficioService.PARAM_ENTIDAD, "BANCO X");
    verify(parametros).setValue(tenant, CoactivaOficioService.PARAM_ENTIDAD, "BANECUADOR B.P.");
    verify(parametros, never()).setValue(eq(otroTenant), any(), any());
  }
}
