package com.lexia.api.modules.expedientes.coactivas.ia;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteService;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipante;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipanteRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class CoactivaPersonasSincronizadorTest {

  private static final UUID TENANT = UUID.randomUUID();
  private static final UUID EXPEDIENTE = UUID.randomUUID();

  private final CoactivaParticipanteRepository repo = mock(CoactivaParticipanteRepository.class);
  private final CoactivaPersonasSincronizador sincronizador = new CoactivaPersonasSincronizador(repo);

  private void existentes(List<CoactivaParticipante> lista) {
    when(repo.findByTenantIdAndExpedienteIdAndDeletedAtIsNullOrderByOrdenAsc(eq(TENANT), eq(EXPEDIENTE)))
        .thenReturn(lista);
  }

  private CoactivaParticipante participante(String rol, int orden, String nombre, String cedula) {
    CoactivaParticipante p = CoactivaParticipante.create(TENANT, EXPEDIENTE, rol, orden, nombre, "IA");
    if (cedula != null) {
      p.setIdentificacion(cedula, CoactivaExpedienteService.tipoIdentificacionDe(cedula));
    }
    return p;
  }

  private List<CoactivaParticipante> guardados() {
    ArgumentCaptor<CoactivaParticipante> captor = ArgumentCaptor.forClass(CoactivaParticipante.class);
    verify(repo, atLeast(0)).save(captor.capture());
    return captor.getAllValues();
  }

  @Test
  void agregaElSegundoDeudorPrincipalConSuCedula() {
    existentes(List.of(participante(CoactivaParticipante.DEUDOR, 1, "MORA DELGADO ROBERT BENIGNO", "1305157479")));

    sincronizador.sincronizar(
        TENANT,
        EXPEDIENTE,
        Map.of(
            "nombre_deudor_principal_2", "ALVIA DELGADO SANTA MARIBEL",
            "cedula_deudor_principal_2", "1305131854"));

    List<CoactivaParticipante> nuevos = guardados();
    assertEquals(1, nuevos.size());
    CoactivaParticipante deudor2 = nuevos.get(0);
    assertEquals(CoactivaParticipante.DEUDOR, deudor2.getRol());
    assertEquals(2, deudor2.getOrden());
    assertEquals("ALVIA DELGADO SANTA MARIBEL", deudor2.getNombreCompleto());
    assertEquals("1305131854", deudor2.getIdentificacion());
  }

  @Test
  void noDuplicaElDeudorDosQueYaExiste() {
    existentes(List.of(participante(CoactivaParticipante.DEUDOR, 2, "ALVIA DELGADO SANTA MARIBEL", "1305131854")));

    sincronizador.sincronizar(
        TENANT,
        EXPEDIENTE,
        Map.of("nombre_deudor_principal_2", "ALVIA DELGADO SANTA MARIBEL", "cedula_deudor_principal_2", "1305131854"));

    verify(repo, never()).save(any());
  }

  @Test
  void noDuplicaComoDeudorAUnaPersonaYaRegistradaComoCodeudor() {
    existentes(List.of(participante(CoactivaParticipante.CODEUDOR, 1, "ALVIA DELGADO SANTA MARIBEL", "1305131854")));

    sincronizador.sincronizar(
        TENANT,
        EXPEDIENTE,
        Map.of("nombre_deudor_principal_2", "ALVIA DELGADO SANTA MARIBEL", "cedula_deudor_principal_2", "1305131854"));

    verify(repo, never()).save(any());
  }

  @Test
  void sinDeudorDosNoCreaDeudorYSiguenLosCodeudoresYGarantes() {
    existentes(List.of(participante(CoactivaParticipante.DEUDOR, 1, "MORA DELGADO ROBERT BENIGNO", "1305157479")));

    sincronizador.sincronizar(
        TENANT,
        EXPEDIENTE,
        Map.of(
            "nombre_codeudor_1", "PERSONA CODEUDORA",
            "cedula_codeudor_1", "1312000001",
            "nombre_garante_solidario_1", "PERSONA GARANTE"));

    List<CoactivaParticipante> nuevos = guardados();
    assertEquals(2, nuevos.size());
    assertEquals(CoactivaParticipante.CODEUDOR, nuevos.get(0).getRol());
    assertEquals(CoactivaParticipante.GARANTE, nuevos.get(1).getRol());
    assertTrue(nuevos.stream().noneMatch(p -> CoactivaParticipante.DEUDOR.equals(p.getRol())));
  }

  @Test
  void noDuplicaComoGaranteAUnaPersonaYaRegistradaConOtroRolAunqueCambienLasTildes() {
    existentes(List.of(participante(CoactivaParticipante.DEUDOR, 1, "BALLÓN DELGADO CINTHIA MARISOL", null)));

    int creados =
        sincronizador.sincronizar(
            TENANT, EXPEDIENTE, Map.of("nombre_garante_solidario_1", "Ballon Delgado Cinthia Marisol"));

    assertEquals(0, creados);
    verify(repo, never()).save(any());
  }

  @Test
  void sinDatosNoConsultaNiGuarda() {
    sincronizador.sincronizar(TENANT, EXPEDIENTE, null);

    verify(repo, never()).findByTenantIdAndExpedienteIdAndDeletedAtIsNullOrderByOrdenAsc(any(), any());
    verify(repo, never()).save(any());
  }
}
