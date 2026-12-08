package com.lexia.api.modules.expedientes.coactivas.expediente;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisis;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisisRepository;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnostico;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnosticoParser;
import com.lexia.api.modules.identity.AuthorizationService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CoactivaChecklistServiceTest {

  private final UUID tenant = UUID.randomUUID();
  private final UUID usuario = UUID.randomUUID();
  private final UUID expediente = UUID.randomUUID();

  private CoactivaExpedienteRepository expedientes;
  private CoactivaAnalisisRepository analisis;
  private CoactivaDiagnosticoParser parser;
  private CoactivaChecklistValidacionRepository validaciones;
  private CoactivaEventoRepository eventos;
  private CoactivaChecklistService service;

  @BeforeEach
  void preparar() {
    expedientes = mock(CoactivaExpedienteRepository.class);
    analisis = mock(CoactivaAnalisisRepository.class);
    parser = mock(CoactivaDiagnosticoParser.class);
    validaciones = mock(CoactivaChecklistValidacionRepository.class);
    eventos = mock(CoactivaEventoRepository.class);
    service =
        new CoactivaChecklistService(
            mock(AuthorizationService.class), expedientes, analisis, parser, validaciones, eventos);
    AuthContext.set(new AuthPrincipal(usuario, null, tenant, null));
    when(expedientes.findByIdAndTenantIdAndDeletedAtIsNull(expediente, tenant))
        .thenReturn(Optional.of(mock(CoactivaExpediente.class)));
    when(validaciones.findByTenantIdAndExpedienteId(tenant, expediente)).thenReturn(List.of());
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  /** Análisis vigente con los tipos dados presentes en documentos_identificados. */
  private void iaDetecta(String... tipos) {
    List<CoactivaDiagnostico.Documento> docs =
        java.util.Arrays.stream(tipos)
            .map(t -> new CoactivaDiagnostico.Documento(t, 1, 2, true))
            .toList();
    CoactivaDiagnostico diag =
        new CoactivaDiagnostico(80, null, null, docs, List.of(), Map.of(), null, "{}");
    CoactivaAnalisis a = mock(CoactivaAnalisis.class);
    when(analisis.vigentesDe(tenant, List.of(expediente))).thenReturn(List.of(a));
    when(a.getResultado()).thenReturn("{}");
    when(parser.parse("{}")).thenReturn(CoactivaDiagnosticoParser.Parse.ok(diag));
  }

  @Test
  void estadoMarcaDetectadoSoloConTodosLosTiposDelItem() {
    iaDetecta("PAGARE", "LIQUIDACION_ACTUALIZADA");

    CoactivaChecklistService.Estado e = service.estado(expediente);

    CoactivaChecklistService.ItemEstado pagare = porCodigo(e, "EXPEDIENTE_ESCANEADO");
    assertFalse(pagare.detectadoIa(), "falta LIQUIDACION_PREVIA: no basta con PAGARE");
    assertTrue(porCodigo(e, "LIQUIDACION").detectadoIa());
    assertFalse(porCodigo(e, "RESPUESTA_ENTIDAD").tieneEquivalencia(), "sin código de IA no hay atajo");
  }

  @Test
  void validarIaGuardaSoloLosDetectadosConOrigenYUsuario() {
    iaDetecta("LIQUIDACION_ACTUALIZADA");

    service.validarIa(expediente, List.of("LIQUIDACION"));

    ArgumentCaptor<CoactivaChecklistValidacion> captor = ArgumentCaptor.forClass(CoactivaChecklistValidacion.class);
    verify(validaciones).save(captor.capture());
    assertEquals("LIQUIDACION", captor.getValue().getItemCodigo());
    assertEquals(CoactivaChecklistValidacion.ORIGEN_IA, captor.getValue().getOrigen());
    assertEquals(usuario, captor.getValue().getValidadoPor());
    verify(eventos).save(any(CoactivaEvento.class));
  }

  @Test
  void validarIaRechazaUnItemNoDetectadoOSinEquivalencia() {
    iaDetecta("LIQUIDACION_ACTUALIZADA");

    assertThrows(ApiException.class, () -> service.validarIa(expediente, List.of("EXPEDIENTE_ESCANEADO")));
    assertThrows(ApiException.class, () -> service.validarIa(expediente, List.of("RESPUESTA_ENTIDAD")));
    verify(validaciones, org.mockito.Mockito.never()).save(any());
  }

  @Test
  void validarManualSirveParaCualquierItemYNoSeRepite() {
    CoactivaChecklistValidacion ya = CoactivaChecklistValidacion.nueva(tenant, expediente, "RESPUESTA_ENTIDAD", "MANUAL", usuario);
    when(validaciones.findByTenantIdAndExpedienteId(tenant, expediente)).thenReturn(List.of(ya));

    assertThrows(ApiException.class, () -> service.validarManual(expediente, "RESPUESTA_ENTIDAD"));
    assertThrows(ApiException.class, () -> service.validarManual(expediente, "NO_EXISTE"));
  }

  @Test
  void expedienteDeOtroTenantNoSeVe() {
    when(expedientes.findByIdAndTenantIdAndDeletedAtIsNull(expediente, tenant)).thenReturn(Optional.empty());

    assertThrows(ApiException.class, () -> service.estado(expediente));
  }

  private static CoactivaChecklistService.ItemEstado porCodigo(CoactivaChecklistService.Estado e, String codigo) {
    return e.items().stream().filter(i -> i.codigo().equals(codigo)).findFirst().orElseThrow();
  }
}
