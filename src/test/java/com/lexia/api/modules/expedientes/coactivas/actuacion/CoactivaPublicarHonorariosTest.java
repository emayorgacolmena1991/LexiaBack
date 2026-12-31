package com.lexia.api.modules.expedientes.coactivas.actuacion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.common.api.ApiException;
import com.lexia.api.common.storage.ArchivoStorage;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaPlantillaDataMapper.PlantillaDatos;
import com.lexia.api.modules.expedientes.coactivas.archivos.CoactivaArchivoRepository;
import com.lexia.api.modules.expedientes.coactivas.archivos.CoactivaArchivoStorage;
import com.lexia.api.modules.expedientes.coactivas.archivos.CoactivaArchivoStorage.StoredFile;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteService;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoService;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisisRepository;
import com.lexia.api.modules.expedientes.minutas.DocxMinutaRenderer;
import com.lexia.api.modules.expedientes.minutas.DocxPdfConverter;
import com.lexia.api.modules.identity.AuthorizationService;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Emitir la providencia fija el abono, y nunca firma un .docx impreso con otros honorarios. */
class CoactivaPublicarHonorariosTest {

  private static final String PROVIDENCIA = "honorarios-abono-providencia";
  private static final String INFORME = "honorarios-abono-informe";

  private final UUID tenant = UUID.randomUUID();
  private final UUID expedienteId = UUID.randomUUID();
  private final UUID abonoId = UUID.randomUUID();

  private final CoactivaDocumentoDraftRepository drafts = mock(CoactivaDocumentoDraftRepository.class);
  private final CoactivaPlantillaRepository plantillas = mock(CoactivaPlantillaRepository.class);
  private final CoactivaPlantillaDataMapper mapper = mock(CoactivaPlantillaDataMapper.class);
  private final CoactivaAbonoService abonos = mock(CoactivaAbonoService.class);
  private final CoactivaExpediente expediente = mock(CoactivaExpediente.class);
  private CoactivaGenerationService service;

  @BeforeEach
  void preparar() {
    AuthContext.set(new AuthPrincipal(UUID.randomUUID(), null, tenant, null));
    CoactivaExpedienteService expedientes = mock(CoactivaExpedienteService.class);
    when(expedientes.require(tenant, expedienteId)).thenReturn(expediente);
    when(expediente.getId()).thenReturn(expedienteId);
    when(expediente.getTenantId()).thenReturn(tenant);
    when(expediente.getEtapaVerificada()).thenReturn("HONORARIOS");
    CoactivaPlantilla plantilla = mock(CoactivaPlantilla.class);
    when(plantilla.getEtapa()).thenReturn("HONORARIOS");
    when(plantilla.getNombre()).thenReturn("Honorarios.docx");
    when(plantilla.generable()).thenReturn(true);
    when(plantilla.getRutaDocx()).thenReturn("templates/coactivas/x.docx");
    when(plantillas.findByTenantIdAndCodigoAndActivoTrue(eq(tenant), anyString()))
        .thenReturn(Optional.of(plantilla));
    DocxMinutaRenderer renderer = mock(DocxMinutaRenderer.class);
    when(renderer.tags(anyString())).thenReturn(List.of("monto_honorarios"));
    CoactivaArchivoStorage storage = mock(CoactivaArchivoStorage.class);
    when(storage.storeBytes(any(), any(), any(), any())).thenReturn(new StoredFile("ruta", "sha", 1));
    CoactivaActuacionRepository actuaciones = mock(CoactivaActuacionRepository.class);
    when(actuaciones.save(any())).thenAnswer(i -> i.getArgument(0));
    ArchivoStorage archivosStorage = mock(ArchivoStorage.class);
    when(archivosStorage.leer(any())).thenReturn(new byte[] {1});
    CoactivaAnalisisRepository analisis = mock(CoactivaAnalisisRepository.class);
    when(analisis.findFirstByTenantIdAndExpedienteIdAndEstadoOrderByCreatedAtDesc(any(), any(), any()))
        .thenReturn(Optional.empty());
    service =
        new CoactivaGenerationService(
            mock(AuthorizationService.class), expedientes, plantillas, drafts, actuaciones,
            mock(CoactivaArchivoRepository.class), storage, mapper, analisis, null, renderer,
            mock(DocxPdfConverter.class), new ObjectMapper(), archivosStorage, abonos, "America/Guayaquil");
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  @Test
  void emitirLaProvidenciaFijaElAbono() {
    CoactivaDocumentoDraft draft = impreso(PROVIDENCIA, "55.78");
    valorDeHoy("55.78");

    service.publicar(expedienteId, PROVIDENCIA, null, Set.of(abonoId));

    verify(abonos).fijarAlEmitir(expediente, Set.of(abonoId));
    assertNotNull(draft.getActuacionId());
  }

  @Test
  void elInformeNoFijaElAbono() {
    impreso(INFORME, "55.78");
    valorDeHoy("55.78");

    service.publicar(expedienteId, INFORME, null, Set.of(abonoId));

    verify(abonos, never()).fijarAlEmitir(any(), any());
  }

  @Test
  void siLaTasaCambioTrasLaVistaPreviaNoEmite() {
    CoactivaDocumentoDraft draft = impreso(PROVIDENCIA, "57.27");
    valorDeHoy("55.78");
    // Reabrir las variables sin volver a imprimir no debe ocultar la diferencia.
    service.variables(expedienteId, PROVIDENCIA, Set.of(abonoId));

    ApiException error =
        assertThrows(ApiException.class, () -> service.publicar(expedienteId, PROVIDENCIA, null, Set.of(abonoId)));

    assertEquals("HONORARIOS_DESACTUALIZADOS", error.getCode());
    assertNull(draft.getActuacionId());
    verify(abonos, never()).fijarAlEmitir(any(), any());
  }

  @Test
  void losDocumentosPorAbonoSalenEnCualquierEtapaConfirmada() {
    when(expediente.getEtapaVerificada()).thenReturn("EMBARGO");
    for (String tipo : List.of(PROVIDENCIA, INFORME)) {
      impreso(tipo, "55.78");
      valorDeHoy("55.78");
      assertNotNull(service.publicar(expedienteId, tipo, null, Set.of(abonoId)));
    }

    ApiException otro =
        assertThrows(
            ApiException.class, () -> service.variables(expedienteId, "honorarios-providencia", Set.of()));
    assertEquals("PLANTILLA_ETAPA", otro.getCode());

    when(expediente.getEtapaVerificada()).thenReturn(null);
    assertThrows(
        ApiException.class, () -> service.variables(expedienteId, PROVIDENCIA, Set.of(abonoId)));
  }

  private CoactivaDocumentoDraft impreso(String tipo, String honorarios) {
    CoactivaDocumentoDraft draft =
        CoactivaDocumentoDraft.crear(tenant, expedienteId, UUID.randomUUID(), tipo, null, Set.of(abonoId));
    draft.guardar("{\"monto_honorarios\":\"" + honorarios + "\"}", null, "{}", "ruta.docx", 0);
    when(drafts.findByTenantIdAndExpedienteIdAndActuacionTipoAndAbonoId(tenant, expedienteId, tipo, abonoId))
        .thenReturn(Optional.of(draft));
    return draft;
  }

  private void valorDeHoy(String honorarios) {
    when(mapper.mapear(expediente, Set.of(abonoId)))
        .thenReturn(new PlantillaDatos(Map.of("monto_honorarios", honorarios), List.of(), true));
  }
}
