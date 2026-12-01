package com.lexia.api.modules.expedientes.cierre;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.caso.BorradorPromocionService;
import com.lexia.api.modules.expedientes.caso.LegalCase;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.expedientes.comparecientes.ComparecientesService;
import com.lexia.api.modules.expedientes.escrituracion.core.ObservacionesPorDocumento;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFileRepository;
import com.lexia.api.modules.expedientes.minutas.DocxMinutaRenderer;
import com.lexia.api.modules.expedientes.minutas.MinutaGenerationService;
import com.lexia.api.modules.expedientes.minutas.MinutaViviendaData;
import com.lexia.api.modules.expedientes.reglas.ProductoBiessService;
import com.lexia.api.modules.expedientes.requisitos.ExpedienteCondicionRepository;
import com.lexia.api.modules.tenancy.TenantParameterService;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;

/** Datos del informe legal: valor manual gana, propuesto sin edición, cuantía y no tocar la minuta. */
class CierreInformeCamposTest {

  private static final UUID TENANT = UUID.randomUUID();
  private static final UUID CASO = UUID.randomUUID();

  private final LegalCaseRepository legalCases = mock(LegalCaseRepository.class);
  private final MinutaGenerationService minutas = mock(MinutaGenerationService.class);
  private final LegalCase legalCase = mock(LegalCase.class);
  private final MinutaViviendaData minuta = new MinutaViviendaData();
  private CierreExpedienteService service;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    AuthContext.set(new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(), TENANT, UUID.randomUUID()));
    ObjectProvider<ComparecientesService> comparecientes = mock(ObjectProvider.class);
    when(comparecientes.getIfAvailable()).thenReturn(mock(ComparecientesService.class));
    ObjectProvider<TenantParameterService> parametros = mock(ObjectProvider.class);
    BorradorPromocionService promocion = mock(BorradorPromocionService.class);
    when(promocion.expedienteOficial(CASO)).thenReturn(Optional.of(CASO));
    service =
        new CierreExpedienteService(
            legalCases,
            mock(WritingFileRepository.class),
            mock(ExpedienteCondicionRepository.class),
            comparecientes,
            minutas,
            mock(ProductoBiessService.class),
            new DocxMinutaRenderer(),
            mock(ObservacionesPorDocumento.class),
            promocion,
            parametros);
    when(legalCase.getId()).thenReturn(CASO);
    when(legalCases.findByIdAndTenantIdAndDeletedAtIsNull(CASO, TENANT)).thenReturn(Optional.of(legalCase));
    when(minutas.datosConsolidados(any(), any())).thenReturn(minuta);

    minuta.setParroquiaInmueble("Tarqui");
    minuta.setCantonInmueble("Guayaquil");
    minuta.setProvinciaInmueble("Guayas");
    minuta.setMontoPrestamo("85000");
    minuta.setDescripcionInmuebleHipoteca("Departamento 3B del edificio Sol, planta baja");
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  @Test
  void sinEdicionSeUsaElValorPropuestoDeLaMinuta() {
    var campos = service.obtener(CASO).camposInforme();

    assertEquals("Tarqui", campos.parroquia().valor());
    assertEquals(CierreExpedienteService.ORIGEN_PROPUESTO, campos.parroquia().origen());
    assertEquals("85.000,00", campos.cuantia().valor());
    assertEquals(CierreExpedienteService.ORIGEN_PROPUESTO, campos.cuantia().origen());
  }

  @Test
  void valorManualGanaAlPropuesto() {
    when(legalCase.getCierreParroquia()).thenReturn("Ximena");
    when(legalCase.getCierreCuantia()).thenReturn(new BigDecimal("90000.00"));

    var campos = service.obtener(CASO).camposInforme();

    assertEquals("Ximena", campos.parroquia().valor());
    assertEquals(CierreExpedienteService.ORIGEN_MANUAL, campos.parroquia().origen());
    assertEquals("90.000,00", campos.cuantia().valor());
    assertEquals(CierreExpedienteService.ORIGEN_MANUAL, campos.cuantia().origen());
  }

  @Test
  void cuantiaSeAceptaConFormatoDeMinutaOSinSeparadores() {
    assertEquals(0, new BigDecimal("85000").compareTo(CierreExpedienteService.cuantia("85.000,00")));
    assertEquals(0, new BigDecimal("85000").compareTo(CierreExpedienteService.cuantia("85000")));
    assertNull(CierreExpedienteService.cuantia("  "));
    assertThrows(ApiException.class, () -> CierreExpedienteService.cuantia("abc"));
    assertThrows(ApiException.class, () -> CierreExpedienteService.cuantia("0"));
  }

  @Test
  void editarElCierreNoCambiaLaMinuta() {
    service.guardar(
        CASO,
        new CierreExpedienteService.DatosCierreRequest(
            null, null, null, null, "Ximena", null, null, "85000", null));

    verify(legalCase)
        .setDatosInforme(
            eq("Ximena"),
            isNull(),
            isNull(),
            argThat(n -> n != null && n.compareTo(new BigDecimal("85000")) == 0),
            isNull());
    verify(minutas, never()).guardar(any(), any(), any());
    verify(minutas, never()).guardarPorMinuta(any(), any());
    assertEquals("Tarqui", minuta.getParroquiaInmueble());
  }

  @Test
  void camposVaciosVuelvenAlPropuesto() {
    service.guardar(
        CASO,
        new CierreExpedienteService.DatosCierreRequest(
            null, null, null, null, " ", null, null, "", null));

    verify(legalCase).setDatosInforme(isNull(), isNull(), isNull(), isNull(), isNull());
    assertTrue(service.obtener(CASO).camposInforme().parroquia().valor().equals("Tarqui"));
  }
}
