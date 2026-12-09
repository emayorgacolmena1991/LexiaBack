package com.lexia.api.modules.expedientes.requisitos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.expedientes.comparecientes.ComparecienteRepository;
import com.lexia.api.modules.expedientes.documentos.LegalDocument;
import com.lexia.api.modules.expedientes.requisitos.VigenciaDocumentoService.EstadoVigencia;
import com.lexia.api.modules.expedientes.requisitos.VigenciaDocumentoService.ResultadoVigencia;
import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore;
import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore.DocumentoExtraidoDTO;
import com.lexia.api.modules.tenancy.TenantParameterService;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Fase 5: vigencias de un borrador calculadas desde datosClave del estudio, sin LegalDocument. */
class VigenciaBorradorTest {

  private static final UUID TENANT = UUID.fromString("b1000000-0000-7000-8000-000000000001");
  private static final ZoneId ZONA = ZoneId.of("America/Guayaquil");

  private final VigenciaDocumentoService svc =
      new VigenciaDocumentoService(
          mock(DocumentosExtraidosStore.class),
          mock(TenantParameterService.class),
          mock(ComparecienteRepository.class));

  private static DocumentoExtraidoDTO doc(String tipo, Map<String, String> datos) {
    return new DocumentoExtraidoDTO(null, tipo, "Doc " + tipo, "", datos);
  }

  private static String hace(long dias) {
    return LocalDate.now(ZONA).minusDays(dias).toString();
  }

  @Test
  void certificadoEmitidoHaceDiezDiasEstaVigente() {
    List<ResultadoVigencia> r =
        svc.calcularDesdeEstudio(
            TENANT,
            List.of(doc("CERTIFICADO_PRESENTACION", Map.of("fechaEmision", hace(10)))),
            List.of());

    assertEquals(1, r.size());
    assertEquals(EstadoVigencia.VIGENTE, r.get(0).estado());
    assertNull(r.get(0).documentId(), "borrador: sin LegalDocument, id null");
  }

  @Test
  void certificadoEmitidoHaceMasDeNoventaDiasEstaVencido() {
    List<ResultadoVigencia> r =
        svc.calcularDesdeEstudio(
            TENANT,
            List.of(doc("CERTIFICADO_PRESENTACION", Map.of("fechaEmision", hace(120)))),
            List.of());

    assertEquals(EstadoVigencia.VENCIDO, r.get(0).estado());
  }

  @Test
  void sinFechaEmisionQuedaSinFecha() {
    List<ResultadoVigencia> r =
        svc.calcularDesdeEstudio(
            TENANT, List.of(doc("CERTIFICADO_PRESENTACION", Map.of())), List.of());

    assertEquals(EstadoVigencia.SIN_FECHA, r.get(0).estado());
  }

  @Test
  void tipoOtroYSinTipoSeOmiten() {
    List<ResultadoVigencia> r =
        svc.calcularDesdeEstudio(
            TENANT,
            List.of(
                doc(LegalDocument.TIPO_OTRO, Map.of("fechaEmision", hace(1))),
                doc(" ", Map.of("fechaEmision", hace(1)))),
            List.of());

    assertTrue(r.isEmpty());
  }

  @Test
  void dosHistoriasDeDominioBorradorDanDosFilasConSusFechas() {
    List<ResultadoVigencia> r =
        svc.calcularDesdeEstudio(
            TENANT,
            List.of(
                doc("HISTORIA_DOMINIO", Map.of("fechaVencimiento", "2030-01-10")),
                doc("HISTORIA_DOMINIO", Map.of("fechaVencimiento", "2031-05-20"))),
            List.of());

    assertEquals(2, r.size());
    assertEquals("2030-01-10", r.get(0).fechaEfectiva());
    assertEquals("2031-05-20", r.get(1).fechaEfectiva());
  }

  @Test
  void expedientePersistidoUsaLosDatosClaveDeCadaDocumentoPorId() {
    DocumentosExtraidosStore store = mock(DocumentosExtraidosStore.class);
    VigenciaDocumentoService s =
        new VigenciaDocumentoService(
            store, mock(TenantParameterService.class), mock(ComparecienteRepository.class));
    UUID caso = UUID.randomUUID();
    UUID docA = UUID.randomUUID();
    UUID docB = UUID.randomUUID();
    when(store.cargar(caso, TENANT))
        .thenReturn(
            List.of(
                new DocumentoExtraidoDTO(
                    docA.toString(), "HISTORIA_DOMINIO", "A", "",
                    Map.of("fechaVencimiento", "2030-01-10")),
                new DocumentoExtraidoDTO(
                    docB.toString(), "HISTORIA_DOMINIO", "B", "",
                    Map.of("fechaVencimiento", "2031-05-20"))));
    List<LegalDocument> docs = List.of(legal(docA, "HISTORIA_DOMINIO"), legal(docB, "HISTORIA_DOMINIO"));

    List<ResultadoVigencia> r = s.calcular(TENANT, caso, docs, List.of());

    assertEquals(2, r.size());
    assertEquals("2030-01-10", r.get(0).fechaEfectiva());
    assertEquals("2031-05-20", r.get(1).fechaEfectiva());
  }

  @Test
  void respaldoPorTipoSoloSiHayUnicoExtraidoDeEseTipo() {
    DocumentosExtraidosStore store = mock(DocumentosExtraidosStore.class);
    VigenciaDocumentoService s =
        new VigenciaDocumentoService(
            store, mock(TenantParameterService.class), mock(ComparecienteRepository.class));
    UUID caso = UUID.randomUUID();
    UUID docA = UUID.randomUUID();
    UUID docB = UUID.randomUUID();
    when(store.cargar(caso, TENANT))
        .thenReturn(
            List.of(
                new DocumentoExtraidoDTO(
                    "otro-id", "HISTORIA_DOMINIO", "X", "", Map.of("fechaVencimiento", "2030-01-10"))));
    List<ResultadoVigencia> unico =
        s.calcular(TENANT, caso, List.of(legal(docA, "HISTORIA_DOMINIO")), List.of());
    assertEquals("2030-01-10", unico.get(0).fechaEfectiva());

    when(store.cargar(caso, TENANT))
        .thenReturn(
            List.of(
                new DocumentoExtraidoDTO("x1", "HISTORIA_DOMINIO", "X", "", Map.of("fechaVencimiento", "2030-01-10")),
                new DocumentoExtraidoDTO("x2", "HISTORIA_DOMINIO", "Y", "", Map.of("fechaVencimiento", "2031-05-20"))));
    List<ResultadoVigencia> ambiguo =
        s.calcular(TENANT, caso, List.of(legal(docB, "HISTORIA_DOMINIO")), List.of());
    assertEquals(EstadoVigencia.SIN_FECHA, ambiguo.get(0).estado());
  }

  private static LegalDocument legal(UUID id, String tipo) {
    LegalDocument d = mock(LegalDocument.class);
    when(d.getId()).thenReturn(id);
    when(d.getName()).thenReturn("Doc " + tipo);
    when(d.getDocType()).thenReturn(tipo);
    return d;
  }
}
