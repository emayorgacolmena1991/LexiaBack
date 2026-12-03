package com.lexia.api.modules.expedientes.minutas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.modules.expedientes.caso.LegalCase;
import com.lexia.api.modules.expedientes.documentos.ExtractedData;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import com.lexia.api.modules.ia.llm.AnalisisDocumentoService;
import com.lexia.api.modules.ia.llm.AnalisisDocumentoService.ExtraccionMinutaVivienda;
import com.lexia.api.modules.ia.ocr.OcrSessionCacheService;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Paso 5: una extracción IA por expediente y plantilla. Contrato y minuta son actos distintos (no
 * comparten variables ni prompt), así que cada uno hace su propia llamada; repetir la misma
 * plantilla no vuelve a llamar al LLM.
 */
class ExtraccionMinutaCacheTest {

  private static final UUID TENANT = UUID.randomUUID();
  private static final UUID CASO = UUID.randomUUID();
  private static final String PRODUCTO = "VIV_HIPOTECADA_BIESS";

  @Test
  void contratoYMinutaHacenUnaExtraccionCadaUnoYRepetirLaPlantillaUsaLaCache() {
    List<ExtractedData> filas = new ArrayList<>();
    ExtractedDataRepository repo = mock(ExtractedDataRepository.class);
    when(repo.findByCaseIdAndTenantIdAndFieldGroupOrderByFieldLabelAsc(eq(CASO), eq(TENANT), anyString()))
        .thenAnswer(c -> List.copyOf(filas));
    when(repo.save(any()))
        .thenAnswer(
            c -> {
              filas.add(c.getArgument(0));
              return c.getArgument(0);
            });
    doAnswer(c -> filas.remove(c.getArgument(0))).when(repo).delete(any());

    AnalisisDocumentoService analisis = mock(AnalisisDocumentoService.class);
    when(analisis.isConfigured()).thenReturn(true);
    when(analisis.extraerMinutaVivienda(anyString(), anyString(), anyString()))
        .thenReturn(ExtraccionMinutaVivienda.ok(new MinutaViviendaData()));
    OcrSessionCacheService ocr = mock(OcrSessionCacheService.class);
    when(ocr.getConsolidated(anyString())).thenReturn("OCR consolidado");

    ObjectMapper mapper = new ObjectMapper().configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
    ExtraccionMinutaCache cache = new ExtraccionMinutaCache(repo, mapper);
    // Solo se usan el LLM, el OCR y la caché; el resto de dependencias no entra en la extracción.
    MinutaGenerationService service =
        new MinutaGenerationService(
            null, null, null, null, null, ocr, analisis, new MinutaTemplateCatalog(),
            new DocxMinutaRenderer(), null, null, mapper, null, null, null, null, null, null,
            null, cache);

    LegalCase legalCase = mock(LegalCase.class);
    when(legalCase.getId()).thenReturn(CASO);

    assertNotNull(service.extraerConIaCacheada(TENANT, CASO, legalCase, null, PRODUCTO, "CONTRATO_MUTUO"));
    service.extraerConIaCacheada(TENANT, CASO, legalCase, null, PRODUCTO, "CONTRATO_MUTUO");
    service.extraerConIaCacheada(TENANT, CASO, legalCase, null, PRODUCTO, "MINUTA_COMPRAVENTA");
    service.extraerConIaCacheada(TENANT, CASO, legalCase, null, PRODUCTO, "MINUTA_COMPRAVENTA");

    verify(analisis, times(2)).extraerMinutaVivienda(anyString(), eq(PRODUCTO), anyString());
    assertEquals(2, filas.size());
  }
}
