package com.lexia.api.modules.expedientes.cierre;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.caso.BorradorPromocionService;
import com.lexia.api.modules.expedientes.caso.LegalCase;
import com.lexia.api.modules.expedientes.caso.LegalCaseRepository;
import com.lexia.api.modules.expedientes.comparecientes.Compareciente;
import com.lexia.api.modules.expedientes.comparecientes.ComparecientesService;
import com.lexia.api.modules.expedientes.comparecientes.RolCompareciente;
import com.lexia.api.modules.expedientes.escrituracion.core.ObservacionesPorDocumento;
import com.lexia.api.modules.expedientes.escrituracion.core.WritingFileRepository;
import com.lexia.api.modules.expedientes.minutas.DocxMinutaRenderer;
import com.lexia.api.modules.expedientes.minutas.MinutaGenerationService;
import com.lexia.api.modules.expedientes.minutas.MinutaViviendaData;
import com.lexia.api.modules.expedientes.reglas.ProductoBiessService;
import com.lexia.api.modules.expedientes.requisitos.ExpedienteCondicion;
import com.lexia.api.modules.expedientes.requisitos.ExpedienteCondicionRepository;
import com.lexia.api.modules.tenancy.TenantParameterService;
import java.io.ByteArrayInputStream;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;

/** Servicio de cierre con dependencias simuladas y datos sintéticos (sin base de datos). */
class CierreExpedienteServiceTest {

  private static final UUID TENANT = UUID.randomUUID();
  private static final UUID CASO = UUID.randomUUID();

  private final LegalCaseRepository legalCases = mock(LegalCaseRepository.class);
  private final WritingFileRepository writingFiles = mock(WritingFileRepository.class);
  private final ExpedienteCondicionRepository condiciones = mock(ExpedienteCondicionRepository.class);
  private final ComparecientesService comparecientesService = mock(ComparecientesService.class);
  private final MinutaGenerationService minutas = mock(MinutaGenerationService.class);
  private final ObservacionesPorDocumento observaciones = mock(ObservacionesPorDocumento.class);
  private final BorradorPromocionService promocion = mock(BorradorPromocionService.class);
  private final LegalCase legalCase = mock(LegalCase.class);
  private CierreExpedienteService service;

  @BeforeEach
  @SuppressWarnings("unchecked")
  void setUp() {
    AuthContext.set(new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(), TENANT, UUID.randomUUID()));
    ObjectProvider<ComparecientesService> comparecientes = mock(ObjectProvider.class);
    when(comparecientes.getIfAvailable()).thenReturn(comparecientesService);
    ObjectProvider<TenantParameterService> parametros = mock(ObjectProvider.class);
    service =
        new CierreExpedienteService(
            legalCases,
            writingFiles,
            condiciones,
            comparecientes,
            minutas,
            mock(ProductoBiessService.class),
            new DocxMinutaRenderer(),
            observaciones,
            promocion,
            parametros);
    when(legalCase.getId()).thenReturn(CASO);
    when(legalCase.getCode()).thenReturn("LEX-1");
    when(legalCase.getNumeroInstancia()).thenReturn("NIP-777");
    when(promocion.expedienteOficial(CASO)).thenReturn(Optional.of(CASO));
    when(legalCases.findByIdAndTenantIdAndDeletedAtIsNull(CASO, TENANT)).thenReturn(Optional.of(legalCase));
    when(minutas.datosConsolidados(any(), any())).thenReturn(new MinutaViviendaData());
  }

  @AfterEach
  void tearDown() {
    AuthContext.clear();
  }

  private void conFinanciamiento() {
    ExpedienteCondicion condicion = mock(ExpedienteCondicion.class);
    when(condicion.getCondicion()).thenReturn("FINANCIAMIENTO_GASTOS");
    when(condicion.isConfirmada()).thenReturn(true);
    when(condiciones.findByTenantIdAndExpedienteId(TENANT, CASO)).thenReturn(List.of(condicion));
  }

  private static Compareciente persona(RolCompareciente rol, int orden, String nombre, String id) {
    Compareciente c = Compareciente.nuevo(TENANT, CASO, "MANUAL", null);
    c.asignar(rol.parteFija(), rol, orden, nombre, id, null, null, null, null, false, false);
    return c;
  }

  private static String texto(byte[] docx) throws Exception {
    try (var doc = new XWPFDocument(new ByteArrayInputStream(docx));
        var extractor = new XWPFWordExtractor(doc)) {
      return extractor.getText();
    }
  }

  @Test
  void sinFinanciamientoLaCartaNoSeGenera() {
    when(condiciones.findByTenantIdAndExpedienteId(TENANT, CASO)).thenReturn(List.of());
    ApiException e = assertThrows(ApiException.class, () -> service.carta(CASO));
    assertEquals(HttpStatus.CONFLICT, e.getStatus());
    assertEquals(false, service.estadoCarta(CASO).cartaDisponible());
  }

  @Test
  void cartaConUnVendedor() throws Exception {
    conFinanciamiento();
    when(comparecientesService.filas(TENANT, CASO))
        .thenReturn(
            List.of(
                persona(RolCompareciente.COMPRADOR, 0, "Dario Sintetico", "0900000004"),
                persona(RolCompareciente.VENDEDOR, 0, "Ana Prueba", "0900000001")));
    var archivo = service.carta(CASO);
    String t = texto(archivo.bytes());
    assertEquals("carta_financiamiento_LEX-1.docx", archivo.nombre());
    assertTrue(t.contains("Yo ANA PRUEBA con cédula de ciudadanía No. 0900000001, en calidad de VENDEDOR(ES)"));
    assertTrue(t.contains("DARIO SINTETICO con cédula de ciudadanía No. 0900000004"));
    assertTrue(t.contains("NIP-777"));
    assertEquals(2, t.split(CartaFinanciamiento.LINEA_FIRMA, -1).length - 1);
  }

  @Test
  void cartaConTresVendedores() throws Exception {
    conFinanciamiento();
    when(comparecientesService.filas(TENANT, CASO))
        .thenReturn(
            List.of(
                persona(RolCompareciente.COMPRADOR, 0, "Dario Sintetico", "0900000004"),
                persona(RolCompareciente.VENDEDOR, 0, "Ana Prueba", "0900000001"),
                persona(RolCompareciente.CONYUGE_VENDEDOR, 1, "Beto Prueba", "0900000002"),
                persona(RolCompareciente.HEREDERO, 2, "Ceci Prueba", "0900000003")));
    String t = texto(service.carta(CASO).bytes());
    assertTrue(
        t.contains(
            "ANA PRUEBA con cédula de ciudadanía No. 0900000001, BETO PRUEBA con cédula de"
                + " ciudadanía No. 0900000002 y CECI PRUEBA con cédula de ciudadanía No. 0900000003"));
    assertEquals(4, t.split(CartaFinanciamiento.LINEA_FIRMA, -1).length - 1);
  }

  @Test
  void cartaSinCompradoresListaFaltantes() {
    conFinanciamiento();
    when(comparecientesService.filas(TENANT, CASO)).thenReturn(List.of());
    ApiException e = assertThrows(ApiException.class, () -> service.carta(CASO));
    assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.getStatus());
    assertEquals(
        List.of("Compradores (lista de comparecientes o minuta)"), service.estadoCarta(CASO).faltantesCarta());
  }

  @Test
  void informeIncompletoListaFaltantes() {
    when(comparecientesService.filas(TENANT, CASO)).thenReturn(List.of());
    ApiException e = assertThrows(ApiException.class, () -> service.informe(CASO));
    assertEquals(HttpStatus.UNPROCESSABLE_ENTITY, e.getStatus());
    assertTrue(
        service.obtener(CASO).faltantesInforme().stream()
            .map(InformeLegal.Faltante::codigo)
            .toList()
            .contains("NOTARIA"));
  }

  @Test
  void expedienteDeOtroTenantDa404() {
    UUID ajeno = UUID.randomUUID();
    when(promocion.expedienteOficial(ajeno)).thenReturn(Optional.empty());
    for (Runnable accion :
        List.<Runnable>of(
            () -> service.obtener(ajeno),
            () -> service.estadoCarta(ajeno),
            () -> service.carta(ajeno),
            () -> service.informe(ajeno),
            () -> service.correo(ajeno),
            () -> service.guardar(ajeno, null),
            () -> service.guardarPagos(ajeno, null))) {
      ApiException e = assertThrows(ApiException.class, accion::run);
      assertEquals(HttpStatus.NOT_FOUND, e.getStatus());
    }
    verifyNoInteractions(observaciones);
  }
}
