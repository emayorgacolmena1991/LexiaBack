package com.lexia.api.modules.expedientes.comparecientes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.comparecientes.ComparecientesService.ComparecienteRequest;
import com.lexia.api.modules.expedientes.documentos.CaseDocumentoStore;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoService;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorrador;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorradorStore;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

/** Comparecientes escritos con id de borrador antes y después de promover. */
class ComparecientesPromocionTest {

  private static final UUID TENANT = UUID.fromString("d1000000-0000-7000-8000-000000000001");
  private static final UUID BORRADOR = UUID.fromString("d2000000-0000-7000-8000-000000000002");
  private static final UUID OFICIAL = UUID.fromString("d3000000-0000-7000-8000-000000000003");

  private ComparecienteRepository repo;
  private ExpedienteBorradorStore borradores;
  private CaseDocumentoStore caseDocs;
  private ComparecientesService service;

  @BeforeEach
  void preparar() {
    AuthContext.set(new AuthPrincipal(UUID.randomUUID(), null, TENANT, null));
    repo = mock(ComparecienteRepository.class);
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
    service = new ComparecientesService(repo, carga);
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  private static ComparecienteRequest comprador(String nombres) {
    return new ComparecienteRequest(
        null, "COMPRADOR", null, nombres, null, null, null, null, null, false, false);
  }

  @Test
  void comparecienteEscritoConIdDeBorradorTrasPromoverQuedaEnOficial() {
    service.crear(BORRADOR.toString(), comprador("Ana Pérez"));

    ArgumentCaptor<Compareciente> guardados = ArgumentCaptor.forClass(Compareciente.class);
    verify(repo).save(guardados.capture());
    assertEquals(OFICIAL, guardados.getValue().getExpedienteId());
    verify(repo, never())
        .save(org.mockito.ArgumentMatchers.argThat(c -> BORRADOR.equals(c.getExpedienteId())));
  }

  @Test
  void comparecienteEscritoConIdOficialSeVeEnOficial() {
    service.crear(OFICIAL.toString(), comprador("Luis Soto"));

    ArgumentCaptor<Compareciente> guardados = ArgumentCaptor.forClass(Compareciente.class);
    verify(repo).save(guardados.capture());
    assertEquals(OFICIAL, guardados.getValue().getExpedienteId());
  }

  @Test
  void compareciente_delBorrador_seMudaAlOficialSinDuplicar() {
    // Ana ya está en el oficial; en el borrador hay una copia de Ana y un compareciente distinto.
    service.crear(OFICIAL.toString(), comprador("Ana Pérez"));
    ArgumentCaptor<Compareciente> oficial = ArgumentCaptor.forClass(Compareciente.class);
    verify(repo).save(oficial.capture());
    Compareciente anaOficial = oficial.getValue();

    service.crear(BORRADOR.toString(), comprador("Ana Pérez"));
    ArgumentCaptor<Compareciente> borrador = ArgumentCaptor.forClass(Compareciente.class);
    verify(repo, times(2)).save(borrador.capture());
    Compareciente anaBorrador = borrador.getValue();
    Compareciente otro = Compareciente.nuevo(TENANT, BORRADOR, Compareciente.ORIGEN_MANUAL, null);

    when(repo.findByTenantIdAndExpedienteIdOrderByParteAscOrdenAsc(TENANT, OFICIAL))
        .thenReturn(List.of(anaOficial));
    when(repo.findByTenantIdAndExpedienteIdOrderByParteAscOrdenAsc(TENANT, BORRADOR))
        .thenReturn(List.of(anaBorrador, otro));

    service.moverDeBorrador(TENANT, BORRADOR, OFICIAL);

    verify(repo).delete(anaBorrador);
    ArgumentCaptor<List<Compareciente>> movidos = ArgumentCaptor.forClass(List.class);
    verify(repo).saveAll(movidos.capture());
    assertEquals(List.of(otro), movidos.getValue());
    assertEquals(OFICIAL, otro.getExpedienteId());
  }
}
