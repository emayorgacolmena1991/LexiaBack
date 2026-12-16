package com.lexia.api.modules.expedientes.comparecientes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.documentos.CaseDocumentoStore;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoService;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorradorStore;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DatosExtraidos;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Persona;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;

/** Sustitución: la IA no crea vendedores (el banco acreedor no es compareciente). */
class ComparecientesSustitucionTest {

  private static final UUID TENANT = UUID.fromString("d1000000-0000-7000-8000-000000000011");
  private static final UUID OFICIAL = UUID.fromString("d3000000-0000-7000-8000-000000000013");

  private ComparecienteRepository repo;
  private CaseDocumentoStore caseDocs;
  private ComparecientesService service;

  @BeforeEach
  void preparar() {
    AuthContext.set(new AuthPrincipal(UUID.randomUUID(), null, TENANT, null));
    repo = mock(ComparecienteRepository.class);
    caseDocs = mock(CaseDocumentoStore.class);
    ExpedienteBorradorStore borradores = mock(ExpedienteBorradorStore.class);
    CargaDocumentoService carga =
        new CargaDocumentoService(
            null, null, null, null, borradores, caseDocs, mock(ObjectProvider.class));
    service = new ComparecientesService(repo, carga);
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  private void producto(String codigo) {
    when(caseDocs.context(OFICIAL.toString()))
        .thenReturn(new CaseDocumentoStore.CaseFileContext(OFICIAL, TENANT, codigo, "GUAYAQUIL", null));
  }

  private static DatosExtraidos iaConCompradorYVendedor() {
    Persona comprador = new Persona("ARÉVALO TORRES MARÍA LUCÍA", "1712345675", "SOLTERA");
    Persona vendedor = new Persona("PAREDES LUNA JORGE ENRIQUE", "1023456781", "SOLTERO");
    return new DatosExtraidos(null, null, null, List.of(comprador), List.of(vendedor));
  }

  @Test
  void sustitucionDescartaVendedoresQueTraeLaIa() {
    producto("SUSTITUCION_HIPOTECA");

    service.sincronizarDesdeIa(OFICIAL.toString(), iaConCompradorYVendedor());

    ArgumentCaptor<Compareciente> guardados = ArgumentCaptor.forClass(Compareciente.class);
    verify(repo, org.mockito.Mockito.atLeastOnce()).save(guardados.capture());
    assertEquals(1, guardados.getAllValues().size());
    assertTrue(
        guardados.getAllValues().stream()
            .allMatch(c -> c.parteEnum() == RolCompareciente.Parte.COMPRADORA));
  }

  @Test
  void compraventaConservaVendedoresDeLaIa() {
    producto("VIV_TERMINADA_IND");

    service.sincronizarDesdeIa(OFICIAL.toString(), iaConCompradorYVendedor());

    ArgumentCaptor<Compareciente> guardados = ArgumentCaptor.forClass(Compareciente.class);
    verify(repo, org.mockito.Mockito.atLeast(2)).save(guardados.capture());
    assertTrue(
        guardados.getAllValues().stream()
            .anyMatch(c -> c.parteEnum() == RolCompareciente.Parte.VENDEDORA));
  }
}
