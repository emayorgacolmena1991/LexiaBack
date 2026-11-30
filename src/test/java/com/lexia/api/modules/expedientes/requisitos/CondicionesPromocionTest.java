package com.lexia.api.modules.expedientes.requisitos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.documentos.CaseDocumentoStore;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoService;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorrador;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorradorStore;
import com.lexia.api.modules.expedientes.requisitos.CondicionesCasoService.DecisionCondicion;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

/** Condiciones del caso escritas con id de borrador antes y después de promover. */
class CondicionesPromocionTest {

  private static final UUID TENANT = UUID.fromString("c1000000-0000-7000-8000-000000000001");
  private static final UUID BORRADOR = UUID.fromString("c2000000-0000-7000-8000-000000000002");
  private static final UUID OFICIAL = UUID.fromString("c3000000-0000-7000-8000-000000000003");
  private static final String CONDICION_A = "HEREDEROS";
  private static final String CONDICION_B = "PROPIEDAD_HORIZONTAL";

  private ExpedienteCondicionRepository repo;
  private ExpedienteBorradorStore borradores;
  private CaseDocumentoStore caseDocs;
  private CondicionesCasoService service;

  @BeforeEach
  void preparar() {
    AuthContext.set(new AuthPrincipal(UUID.randomUUID(), null, TENANT, null));
    repo = mock(ExpedienteCondicionRepository.class);
    borradores = mock(ExpedienteBorradorStore.class);
    caseDocs = mock(CaseDocumentoStore.class);

    ExpedienteBorrador promovido =
        ExpedienteBorrador.loaded(BORRADOR, TENANT, "ACTO", "PRODUCTO", "QUITO", "FISICO");
    promovido.setPromotedCaseId(OFICIAL);
    when(borradores.find(BORRADOR, TENANT)).thenReturn(Optional.of(promovido));
    when(caseDocs.context(OFICIAL.toString()))
        .thenReturn(
            new CaseDocumentoStore.CaseFileContext(OFICIAL, TENANT, "PRODUCTO", "QUITO", null));

    CargaDocumentoService carga =
        new CargaDocumentoService(
            null, null, null, null, borradores, caseDocs, mock(ObjectProvider.class));
    service =
        new CondicionesCasoService(
            repo, carga, mock(ObjectProvider.class), mock(ObjectProvider.class), 60000L);
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  @Test
  void condicionEscritaConIdDeBorradorTrasPromoverQuedaEnOficial() {
    service.actualizar(BORRADOR.toString(), List.of(new DecisionCondicion(CONDICION_A, "CONFIRMAR")));

    ArgumentCaptor<ExpedienteCondicion> guardadas = ArgumentCaptor.forClass(ExpedienteCondicion.class);
    verify(repo, org.mockito.Mockito.atLeastOnce()).save(guardadas.capture());
    for (ExpedienteCondicion fila : guardadas.getAllValues()) {
      assertEquals(OFICIAL, fila.getExpedienteId());
    }
    verify(repo, never())
        .save(org.mockito.ArgumentMatchers.argThat(f -> BORRADOR.equals(f.getExpedienteId())));
  }

  @Test
  void condicionEscritaConIdOficialSeVeEnOficial() {
    service.actualizar(OFICIAL.toString(), List.of(new DecisionCondicion(CONDICION_B, "CONFIRMAR")));

    ArgumentCaptor<ExpedienteCondicion> guardadas = ArgumentCaptor.forClass(ExpedienteCondicion.class);
    verify(repo, org.mockito.Mockito.atLeastOnce()).save(guardadas.capture());
    assertTrue(guardadas.getAllValues().stream().allMatch(f -> OFICIAL.equals(f.getExpedienteId())));
  }

  @Test
  void condicionesDelBorradorSeMudanAlOficialSinDuplicar() {
    ExpedienteCondicion yaEnOficial = ExpedienteCondicion.nueva(
        TENANT, OFICIAL, CondicionCaso.de(CONDICION_A).orElseThrow(), ExpedienteCondicion.ORIGEN_MANUAL, null);
    ExpedienteCondicion duplicada = ExpedienteCondicion.nueva(
        TENANT, BORRADOR, CondicionCaso.de(CONDICION_A).orElseThrow(), ExpedienteCondicion.ORIGEN_MANUAL, null);
    ExpedienteCondicion nueva = ExpedienteCondicion.nueva(
        TENANT, BORRADOR, CondicionCaso.de(CONDICION_B).orElseThrow(), ExpedienteCondicion.ORIGEN_MANUAL, null);

    when(repo.findByTenantIdAndExpedienteId(TENANT, OFICIAL)).thenReturn(List.of(yaEnOficial));
    when(repo.findByTenantIdAndExpedienteId(TENANT, BORRADOR)).thenReturn(List.of(duplicada, nueva));

    service.moverDeBorrador(TENANT, BORRADOR, OFICIAL);

    verify(repo).delete(duplicada);
    ArgumentCaptor<List<ExpedienteCondicion>> movidas = ArgumentCaptor.forClass(List.class);
    verify(repo).saveAll(movidas.capture());
    assertEquals(List.of(nueva), movidas.getValue());
    assertEquals(OFICIAL, nueva.getExpedienteId());
  }
}
