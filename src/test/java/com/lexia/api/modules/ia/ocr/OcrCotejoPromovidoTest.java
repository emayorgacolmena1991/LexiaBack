package com.lexia.api.modules.ia.ocr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.documentos.DocumentoTextoOcrRepository;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorrador;
import com.lexia.api.modules.expedientes.documentos.ExpedienteBorradorStore;
import com.lexia.api.modules.ia.ocr.OcrFlujoDtos.CotejoResponse;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Caso promovido desde un borrador: el cotejo llega con sessionId = borrador de origen y caseId =
 * expediente promovido. El estudio IA está en el borrador, no en el caso.
 */
class OcrCotejoPromovidoTest {

  private static final UUID TENANT = UUID.fromString("d1000000-0000-7000-8000-000000000012");
  private static final UUID BORRADOR = UUID.fromString("d2000000-0000-7000-8000-000000000012");
  private static final UUID CASO = UUID.fromString("d3000000-0000-7000-8000-000000000012");

  private static final String ESTUDIO_JSON =
      """
      {"expedienteId":"%s","productCode":"SUSTITUCION_HIPOTECA",
       "documentosExtraidos":[
         {"documentoId":"d1","tipoDocumento":"CEDULA","nombre":"cedula.pdf","resumen":"c",
          "datosClave":{"numeroIdentificacion":"1712345675","nombres":"ARÉVALO TORRES MARÍA LUCÍA"}},
         {"documentoId":"d2","tipoDocumento":"PAPELETA","nombre":"papeleta.pdf","resumen":"p",
          "datosClave":{"numeroIdentificacion":"1712345675","nombres":"ARÉVALO TORRES MARÍA LUCÍA"}}
       ]}
      """
          .formatted(BORRADOR);

  private DocumentosExtraidosStore documentos;
  private ExpedienteBorradorStore borradores;
  private OcrCotejoService servicio;

  @BeforeEach
  void preparar() {
    AuthContext.set(new AuthPrincipal(UUID.randomUUID(), null, TENANT, null));
    documentos = mock(DocumentosExtraidosStore.class);
    borradores = mock(ExpedienteBorradorStore.class);
    servicio =
        new OcrCotejoService(
            documentos, borradores, new ObjectMapper(), mock(DocumentoTextoOcrRepository.class));
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  @Test
  void casoPromovidoSinExtraccionUsaElBorradorDeOrigen() {
    // Sin extracción persistida para el caso: el estudio está solo en el borrador de origen.
    when(documentos.cargar(CASO, TENANT)).thenReturn(java.util.List.of());
    ExpedienteBorrador borrador =
        ExpedienteBorrador.loaded(BORRADOR, TENANT, "ACTO", "SUSTITUCION_HIPOTECA", "GUAYAQUIL", "DIGITAL");
    borrador.setDatosExtraidos(ESTUDIO_JSON);
    when(borradores.find(BORRADOR, TENANT)).thenReturn(Optional.of(borrador));

    CotejoResponse resp = servicio.cotejar(BORRADOR.toString(), CASO.toString());

    verify(borradores).find(BORRADOR, TENANT);
    assertTrue(resp.resumen().total() > 0, "el cotejo debe leer el estudio del borrador de origen");
  }

  @Test
  void casoSinExtraccionNiBorradorDeOrigenNoInventaResultado() {
    when(documentos.cargar(any(), any())).thenReturn(java.util.List.of());
    when(borradores.find(any(), any())).thenReturn(Optional.empty());

    CotejoResponse resp = servicio.cotejar(BORRADOR.toString(), CASO.toString());

    assertEquals(0, resp.resumen().total());
  }
}
