package com.lexia.api.modules.ia.ocr;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorradorStore;
import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore.DocumentoExtraidoDTO;
import com.lexia.api.modules.ia.ocr.OcrFlujoDtos.CotejoResponse;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

/** analizar-ia guardó la extracción con el id del borrador; el cotejo llega con el caseId. */
class OcrCotejoCasoBorradorTest {

  @Test
  void cotejaConLaExtraccionDelBorradorCuandoLlegaElCaseId() {
    UUID tenant = UUID.randomUUID();
    UUID caseId = UUID.randomUUID();
    UUID borrador = UUID.randomUUID();
    AuthContext.set(new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(), tenant, UUID.randomUUID()));
    try {
      DocumentosExtraidosStore store = Mockito.mock(DocumentosExtraidosStore.class);
      ExpedienteBorradorStore borradores = Mockito.mock(ExpedienteBorradorStore.class);
      Mockito.when(store.cargar(caseId, tenant)).thenReturn(List.of());
      Mockito.when(store.cargar(borrador, tenant))
          .thenReturn(
              List.of(
                  new DocumentoExtraidoDTO(
                      "d1", "HISTORIA_DOMINIO", "h.pdf", "", Map.of("lindero_norte", "Calle A")),
                  new DocumentoExtraidoDTO(
                      "d2", "AVALUO", "a.pdf", "", Map.of("lindero_norte", "Calle A"))));

      OcrCotejoService servicio = new OcrCotejoService(store, borradores, new ObjectMapper());
      CotejoResponse respuesta = servicio.cotejar(borrador.toString(), caseId.toString());

      assertTrue(respuesta.resumen().total() > 0, "el cotejo debe encontrar la extracción del borrador");
    } finally {
      AuthContext.clear();
    }
  }
}
