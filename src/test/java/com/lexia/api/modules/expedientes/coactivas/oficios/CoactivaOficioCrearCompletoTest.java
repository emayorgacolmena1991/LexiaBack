package com.lexia.api.modules.expedientes.coactivas.oficios;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaOficinaRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipanteRepository;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.EditarOficioCompleto;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.LineaNueva;
import com.lexia.api.modules.expedientes.coactivas.oficios.CoactivaOficioDtos.NuevoOficio;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.identity.TenantParameter;
import com.lexia.api.modules.identity.TenantParameterRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Alta completa de un embargo con una línea: que el flujo no lance excepciones con datos típicos. */
class CoactivaOficioCrearCompletoTest {

  private final UUID tenant = UUID.randomUUID();
  private final UUID usuario = UUID.randomUUID();
  private CoactivaOficioRepository oficios;
  private CoactivaOficioEmbargoRepository lineas;
  private CoactivaOficioExpedienteRepository vinculos;
  private CoactivaExpedienteRepository expedientes;
  private TenantParameterRepository parametros;
  private CoactivaOficioService service;

  @BeforeEach
  void preparar() {
    oficios = mock(CoactivaOficioRepository.class);
    lineas = mock(CoactivaOficioEmbargoRepository.class);
    parametros = mock(TenantParameterRepository.class);
    vinculos = mock(CoactivaOficioExpedienteRepository.class);
    expedientes = mock(CoactivaExpedienteRepository.class);
    service =
        new CoactivaOficioService(
            mock(AuthorizationService.class), oficios, vinculos, lineas,
            expedientes, mock(CoactivaOficinaRepository.class), parametros,
            mock(CoactivaParticipanteRepository.class), mock(CoactivaOficioSugerencias.class), "America/Guayaquil");
    AuthContext.set(new AuthPrincipal(usuario, null, tenant, null));
    parametro(CoactivaOficioService.PARAM_SIGLAS, "ABCD");
    parametro(CoactivaOficioService.PARAM_ENTIDAD, "ENTIDAD X");
    when(oficios.reservar(eq(tenant), eq("EMB"), anyInt(), anyInt())).thenReturn(1);
    // Simula la base: lo guardado se puede volver a leer por id.
    java.util.Map<UUID, CoactivaOficio> guardados = new java.util.HashMap<>();
    when(oficios.saveAndFlush(any())).thenAnswer(i -> {
      CoactivaOficio o = i.getArgument(0);
      guardados.put(o.getId(), o);
      return o;
    });
    when(oficios.save(any())).thenAnswer(i -> {
      CoactivaOficio o = i.getArgument(0);
      guardados.put(o.getId(), o);
      return o;
    });
    when(oficios.findByIdAndTenantIdAndDeletedAtIsNull(any(), eq(tenant)))
        .thenAnswer(i -> Optional.ofNullable(guardados.get(i.getArgument(0))));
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
  void embargoConUnaLineaSeCreaSinErrores() {
    LineaNueva linea =
        new LineaNueva(new BigDecimal("116.76"), "BANCO X", "OFICIO BANCO", "CUENTA X", "TR-1",
            LocalDate.of(2026, 1, 9), true, "GESTION");
    NuevoOficio body =
        new NuevoOficio("EMB", 2026, null, null, "EMBARGO", null, null, null, "068-0000-00000", "PERSONA",
            "MANABI", "PORTOVIEJO", null, null, null, null, List.of(linea), List.of());

    var creado = service.crearCompleto(body);

    assertEquals("0001-2026-ABCD-EMB-ENTIDAD X", creado.numero());
    assertEquals("068-0000-00000", creado.proceso());
    assertEquals(1, org.mockito.Mockito.mockingDetails(lineas).getInvocations().stream()
        .filter(i -> i.getMethod().getName().equals("saveAll")).count());
  }

  @Test
  void embargoConLineaYJuicioVinculadoSeCreaSinErrores() {
    UUID expedienteId = UUID.randomUUID();
    CoactivaExpediente exp = mock(CoactivaExpediente.class);
    when(exp.getId()).thenReturn(expedienteId);
    when(expedientes.findByTenantIdAndIdInAndDeletedAtIsNull(eq(tenant), anyCollection())).thenReturn(List.of(exp));
    LineaNueva linea =
        new LineaNueva(new BigDecimal("116.76"), "BANCO X", "OFICIO BANCO", "CUENTA X", "TR-1",
            LocalDate.of(2026, 1, 9), true, "GESTION");
    NuevoOficio body =
        new NuevoOficio("EMB", 2026, null, null, "EMBARGO", null, null, null, "068-0000-00000", "PERSONA",
            "MANABI", "PORTOVIEJO", null, null, null, null, List.of(linea), List.of(expedienteId));

    var creado = service.crearCompleto(body);

    assertEquals("0001-2026-ABCD-EMB-ENTIDAD X", creado.numero());
    assertEquals(1, org.mockito.Mockito.mockingDetails(vinculos).getInvocations().stream()
        .filter(i -> i.getMethod().getName().equals("saveAll")).count());
  }

  @Test
  void editarCambiaElNumeroYReemplazaLasLineas() {
    LineaNueva linea =
        new LineaNueva(new BigDecimal("116.76"), "BANCO X", "OFICIO BANCO", "CUENTA X", "TR-1",
            LocalDate.of(2026, 1, 9), true, "GESTION");
    NuevoOficio alta =
        new NuevoOficio("EMB", 2026, null, null, "EMBARGO", null, null, null, "068-0000-00000", "PERSONA",
            "MANABI", "PORTOVIEJO", null, null, null, null, List.of(linea), List.of());
    var creado = service.crearCompleto(alta);

    LineaNueva otra = new LineaNueva(new BigDecimal("50"), "BANCO Y", null, null, null, null, null, null);
    EditarOficioCompleto cambio =
        new EditarOficioCompleto("0002-2026-ABCD-EMB-ENTIDAD X", null, "EMBARGO", null, null, null, "068-0000-00000",
            "PERSONA", "MANABI", "PORTOVIEJO", null, null, null, null, List.of(otra));

    var editado = service.editarCompleto(creado.id(), cambio);

    assertEquals("0002-2026-ABCD-EMB-ENTIDAD X", editado.numero());
    verify(lineas).deleteByTenantIdAndOficioId(tenant, creado.id());
  }

  @Test
  void editarRechazaUnNumeroYaUsado() {
    NuevoOficio alta =
        new NuevoOficio("EMB", 2026, null, null, "EMBARGO", null, null, null, null, null,
            null, null, null, null, null, null, List.of(), List.of());
    var creado = service.crearCompleto(alta);
    when(oficios.existsByTenantIdAndNumeroNormalizadoAndDeletedAtIsNull(eq(tenant), anyString())).thenReturn(true);

    EditarOficioCompleto cambio =
        new EditarOficioCompleto("0007-2026-ABCD-EMB-ENTIDAD X", null, null, null, null, null, null,
            null, null, null, null, null, null, null, null);
    RuntimeException e = assertThrows(RuntimeException.class, () -> service.editarCompleto(creado.id(), cambio));

    assertTrue(e.getMessage().contains("Ya existe"));
  }
}
