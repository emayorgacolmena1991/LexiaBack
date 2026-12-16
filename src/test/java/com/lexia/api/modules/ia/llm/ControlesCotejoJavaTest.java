package com.lexia.api.modules.ia.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DocumentoExtraido;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Observacion;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ControlesCotejoJavaTest {

  private static final UUID TENANT = UUID.randomUUID();
  private static final String PRODUCTO = "VIV_TERMINADA_IND";
  private static final String CANTON = "Guayaquil";

  private final ReglasCotejoService reglas = mock(ReglasCotejoService.class);
  private final ControlesCotejoJava controles = new ControlesCotejoJava(reglas, 482);

  /** Una sola regla activa (con su severidad); se devuelve para JAVA y MIXTA. */
  private void activa(String codigo, String severidad) {
    activa(PRODUCTO, codigo, severidad);
  }

  private void activa(String producto, String codigo, String severidad) {
    when(reglas.activas(eq(TENANT), eq(producto), eq(CANTON), anyString(), any()))
        .thenReturn(List.of(new ReglasCotejoService.Regla(codigo, "texto", severidad)));
  }

  private List<Observacion> evaluar(List<DocumentoExtraido> docs) {
    return controles.evaluar(TENANT, PRODUCTO, CANTON, Set.of(), docs);
  }

  private List<Observacion> evaluar(String producto, List<DocumentoExtraido> docs) {
    return controles.evaluar(TENANT, producto, CANTON, Set.of(), docs);
  }

  @Test
  void avaluoPreferencialSobreLimiteSbuObserva() {
    // 228,42 × 482 SBU = 110.098,44 USD
    activa("VIV_TERMINADA_PREF", "R15", "HIGH");

    List<Observacion> obs =
        evaluar("VIV_TERMINADA_PREF", List.of(doc("d2", "AVALUO", Map.of("avaluo", "111000"))));

    assertEquals(1, obs.size());
    assertEquals("R15", obs.get(0).codigo());
    assertEquals("HIGH", obs.get(0).severidad());
    assertEquals("d2", obs.get(0).documentoId());
  }

  @Test
  void avaluoPreferencialBajoLimiteSbuNoObserva() {
    activa("VIV_TERMINADA_PREF", "R15", "HIGH");

    assertTrue(
        evaluar("VIV_TERMINADA_PREF", List.of(doc("d2", "AVALUO", Map.of("avaluo", "110000"))))
            .isEmpty());
  }

  @Test
  void r15SoloAplicaAViviendaPreferencial() {
    activa("VIV_TERMINADA_IND", "R15", "HIGH");

    assertTrue(
        evaluar("VIV_TERMINADA_IND", List.of(doc("d2", "AVALUO", Map.of("avaluo", "500000"))))
            .isEmpty());
  }

  @Test
  void r15SinAvaluoNoObserva() {
    activa("VIV_TERMINADA_PREF", "R15", "HIGH");

    assertTrue(evaluar("VIV_TERMINADA_PREF", List.of(doc("d1", "CEDULA", Map.of()))).isEmpty());
  }

  @Test
  void sbuNoPositivoFallaAlArrancar() {
    assertThrows(IllegalStateException.class, () -> new ControlesCotejoJava(reglas, 0));
  }

  private static DocumentoExtraido doc(String id, String tipo, Map<String, Object> datos) {
    return new DocumentoExtraido(id, tipo, "", datos);
  }

  @Test
  void cedulaConDigitoVerificadorInvalidoUsaLaSeveridadDeLaRegla() {
    activa("R04", "MEDIUM");

    List<Observacion> obs =
        evaluar(List.of(doc("d1", "CEDULA", Map.of("numeroIdentificacion", "1712345676"))));

    assertEquals(1, obs.size());
    assertEquals("R04", obs.get(0).codigo());
    assertEquals("MEDIUM", obs.get(0).severidad());
    assertEquals("d1", obs.get(0).documentoId());
  }

  @Test
  void cedulaValidaNoObserva() {
    activa("R04", "HIGH");

    assertTrue(evaluar(List.of(doc("d1", "CEDULA", Map.of("numeroIdentificacion", "1712345675")))).isEmpty());
  }

  @Test
  void claveCatastralDistintaEntreDocumentosObservaElSegundo() {
    activa("R05", "HIGH");

    List<Observacion> obs =
        evaluar(
            List.of(
                doc("d3", "HISTORIA_DOMINIO", Map.of("claveCatastral", "0901010100100100000")),
                doc("d5", "PREDIAL", Map.of("claveCatastral", "0901010100100100999"))));

    assertEquals(1, obs.size());
    assertEquals("R05", obs.get(0).regla());
    assertEquals("d5", obs.get(0).documentoId());
    assertEquals(List.of("d3"), obs.get(0).documentosRelacionados());
  }

  @Test
  void claveCatastralMismaConOtroFormatoNoObserva() {
    activa("R05", "HIGH");

    assertTrue(
        evaluar(
                List.of(
                    doc("d1", "ESCRITURA", Map.of("claveCatastral", "035-0005-017-0-2-1-1")),
                    doc("d2", "PREDIAL", Map.of("claveCatastral", "35-0005-017-0-2-1"))))
            .isEmpty());
  }

  @Test
  void claveCatastralConCerosYSinSeparadoresNoObserva() {
    activa("R05", "HIGH");

    assertTrue(
        evaluar(
                List.of(
                    doc("d1", "ESCRITURA", Map.of("claveCatastral", "092150-04-04-57-032-000")),
                    doc("d2", "PREDIAL", Map.of("claveCatastral", "092150040457032000"))))
            .isEmpty());
  }

  @Test
  void claveCatastralDeEsquemaDistintoNoObservaEnJava() {
    activa("R05", "HIGH");

    assertTrue(
        evaluar(
                List.of(
                    doc("d1", "ESCRITURA", Map.of("claveCatastral", "AB-123-45")),
                    doc("d2", "PREDIAL", Map.of("claveCatastral", "0901010100100100999"))))
            .isEmpty());
    assertTrue(
        evaluar(
                List.of(
                    doc("d1", "ESCRITURA", Map.of("claveCatastral", "0901-010-100")),
                    doc("d2", "PREDIAL", Map.of("claveCatastral", "09-01-01-01-00-10-0100"))))
            .isEmpty());
  }

  @Test
  void claveCatastralMismoEsquemaUnDigitoDistintoObservaMediumConValoresOriginales() {
    activa("R05", "HIGH");

    List<Observacion> obs =
        evaluar(
            List.of(
                doc("d1", "HISTORIA_DOMINIO", Map.of("claveCatastral", "092150-04-04-57-032-000")),
                doc("d2", "PREDIAL", Map.of("claveCatastral", "092150-04-04-57-032-001"))));

    assertEquals(1, obs.size());
    assertEquals("MEDIUM", obs.get(0).severidad());
    assertTrue(obs.get(0).requiereRevision());
    assertTrue(obs.get(0).evidencia().contains("092150-04-04-57-032-000"));
    assertTrue(obs.get(0).evidencia().contains("092150-04-04-57-032-001"));
  }

  @Test
  void claveCatastralNoRegistraSinValorONoObserva() {
    activa("R05", "HIGH");

    assertTrue(
        evaluar(
                List.of(
                    doc("d1", "ESCRITURA", Map.of("claveCatastral", "0901010100100100000")),
                    doc("d2", "PREDIAL", Map.of("claveCatastral", "NO REGISTRA")),
                    doc("d3", "PREDIAL", Map.of("claveCatastral", "S/N"))))
            .isEmpty());
  }

  @Test
  void claveCatastralDistintaVariasVecesDaUnaSolaObservacion() {
    activa("R05", "HIGH");

    List<Observacion> obs =
        evaluar(
            List.of(
                doc("d1", "ESCRITURA", Map.of("claveCatastral", "0901010100100100000")),
                doc("d2", "PREDIAL", Map.of("claveCatastral", "0901010100100100111")),
                doc("d3", "PREDIAL", Map.of("claveCatastral", "0901010100100100222"))));

    assertEquals(1, obs.size());
  }

  @Test
  void avaluoDistintoEntreDocumentosNoObservaR05() {
    activa("R05", "HIGH");

    assertTrue(
        evaluar(
                List.of(
                    doc("d1", "ESCRITURA", Map.of("avaluo", "120000")),
                    doc("d2", "AVALUO_MUNICIPAL", Map.of("avaluo", "90000"))))
            .isEmpty());
  }

  @Test
  void poderDeMasDeUnAnoSinRazonDeVigenciaObserva() {
    activa("R11", "HIGH");

    List<Observacion> obs = evaluar(List.of(doc("d7", "PODER", Map.of("fechaEmision", "2020-01-15"))));

    assertEquals(1, obs.size());
    assertEquals("d7", obs.get(0).documentoId());
  }

  @Test
  void poderDeMasDeUnAnoConRazonDeVigenciaNoObserva() {
    activa("R11", "HIGH");

    assertTrue(
        evaluar(
                List.of(
                    doc("d7", "PODER", Map.of("fechaEmision", "2020-01-15")),
                    doc("d8", "RAZON_VIGENCIA_PODER", Map.of())))
            .isEmpty());
  }

  @Test
  void areaUrbanaSobreCincoMilObserva() {
    activa("R12", "HIGH");

    List<Observacion> obs =
        evaluar(
            List.of(doc("d5", "FICHA_CATASTRAL", Map.of("zona", "URBANA", "areaTerreno", "5200"))));

    assertEquals(1, obs.size());
    assertEquals("R12", obs.get(0).codigo());
  }

  @Test
  void areaRuralDe5200NoObserva() {
    activa("R12", "HIGH");

    assertTrue(
        evaluar(List.of(doc("d5", "FICHA_CATASTRAL", Map.of("zona", "RURAL", "areaTerreno", "5200"))))
            .isEmpty());
  }

  @Test
  void sinZonaNoObservaSuperficie() {
    activa("R12", "HIGH");

    assertTrue(evaluar(List.of(doc("d5", "PREDIAL", Map.of("areaTerreno", "9000")))).isEmpty());
  }

  @Test
  void avaluoMenorAl125PorCientoDelSaldoObservaElDocumentoDelAvaluo() {
    activa("R14", "HIGH");

    List<Observacion> obs =
        evaluar(
            List.of(
                doc("d1", "LIQUIDACION_HIPOTECA_ANT", Map.of("saldoDeuda", "100000")),
                doc("d2", "AVALUO", Map.of("avaluo", "120000"))));

    assertEquals(1, obs.size());
    assertEquals("d2", obs.get(0).documentoId());
  }

  @Test
  void avaluoIgualAl125PorCientoNoObserva() {
    activa("R14", "HIGH");

    assertTrue(
        evaluar(
                List.of(
                    doc("d1", "LIQUIDACION_HIPOTECA_ANT", Map.of("saldoDeuda", "100000")),
                    doc("d2", "AVALUO", Map.of("avaluo", "125000"))))
            .isEmpty());
  }

  @Test
  void sinSaldoNoObservaAunqueElAvaluoSeaBajo() {
    activa("R14", "HIGH");

    assertTrue(evaluar(List.of(doc("d2", "AVALUO", Map.of("avaluo", "120000")))).isEmpty());
  }

  @Test
  void sinReglasActivasNoObservaNada() {
    assertTrue(evaluar(List.of(doc("d1", "CEDULA", Map.of("numeroIdentificacion", "1712345676")))).isEmpty());
  }

  @Test
  void r18LoteObservaConDocumentoId() {
    activa("VIV_TERMINADA_IND", "R18", "HIGH");

    List<Observacion> obs =
        evaluar("VIV_TERMINADA_IND", List.of(doc("d3", "HISTORIA_DOMINIO", Map.of("tipoInmueble", "LOTE"))));

    assertEquals(1, obs.size());
    assertEquals("R18", obs.get(0).codigo());
    assertEquals("HIGH", obs.get(0).severidad());
    assertEquals("d3", obs.get(0).documentoId());
  }

  @Test
  void r18AreaConstruccionCeroObserva() {
    activa("VIV_TERMINADA_IND", "R18", "HIGH");

    List<Observacion> obs =
        evaluar("VIV_TERMINADA_IND", List.of(doc("d5", "AVALUO", Map.of("areaConstruccion", "0"))));

    assertEquals(1, obs.size());
    assertEquals("d5", obs.get(0).documentoId());
  }

  @Test
  void r18CasaConConstruccionNoObserva() {
    activa("VIV_TERMINADA_IND", "R18", "HIGH");

    List<Observacion> obs =
        evaluar(
            "VIV_TERMINADA_IND",
            List.of(doc("d5", "AVALUO", Map.of("tipoInmueble", "CASA", "areaConstruccion", "120"))));

    assertTrue(obs.isEmpty());
  }

  @Test
  void r18SinDatoNoObserva() {
    activa("VIV_TERMINADA_IND", "R18", "HIGH");

    List<Observacion> obs = evaluar("VIV_TERMINADA_IND", List.of(doc("d5", "AVALUO", Map.of())));

    assertTrue(obs.isEmpty());
  }
}
