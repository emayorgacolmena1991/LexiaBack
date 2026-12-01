package com.lexia.api.modules.expedientes.cierre;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.lexia.api.modules.auth.AuthException;
import com.lexia.api.modules.expedientes.PermisoExpediente;
import com.lexia.api.modules.identity.AuthorizationService;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;

class CierreExpedientePermisosTest {

  private static final UUID CASO = UUID.randomUUID();

  private final CierreExpedienteService service = mock(CierreExpedienteService.class);
  private final AuthorizationService authorization = mock(AuthorizationService.class);
  private CierreExpedienteController controller;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    ObjectProvider<AuthorizationService> provider = mock(ObjectProvider.class, CALLS_REAL_METHODS);
    doReturn(authorization).when(provider).getIfAvailable();
    controller = new CierreExpedienteController(service, provider);
  }

  private static void prohibido(Executable accion) {
    AuthException e = assertThrows(AuthException.class, accion);
    assertEquals(HttpStatus.FORBIDDEN, e.getStatus());
  }

  @Test
  void sinPermisoDeEscrituraNoSeGuarda() {
    doThrow(new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Sin permiso"))
        .when(authorization)
        .requirePermission(PermisoExpediente.ESCRIBIR);
    prohibido(() -> controller.guardar(CASO, null));
    prohibido(() -> controller.guardarPagos(CASO, null));
    verifyNoInteractions(service);
  }

  @Test
  void sinPermisoDeLecturaNoSeDescargaNiSeLee() {
    doThrow(new AuthException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Sin permiso"))
        .when(authorization)
        .requirePermission(PermisoExpediente.LEER);
    prohibido(() -> controller.obtener(CASO));
    prohibido(() -> controller.estado(CASO));
    prohibido(() -> controller.carta(CASO, null));
    prohibido(() -> controller.informe(CASO));
    prohibido(() -> controller.correo(CASO));
    verifyNoInteractions(service);
  }
}
