package com.lexia.api.modules.expedientes.coactivas.expediente;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegado;
import com.lexia.api.modules.expedientes.coactivas.delegados.CoactivaDelegadoRepository;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisis;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisisRepository;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnostico;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnosticoParser;
import com.lexia.api.modules.identity.AuthorizationService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaSugerenciasService.Notificacion;

class CoactivaSugerenciasServiceTest {

  private static final LocalDate D1 = LocalDate.of(2026, 3, 10);
  private static final LocalDate D2 = LocalDate.of(2026, 3, 20);
  private static final LocalDate D3 = LocalDate.of(2026, 4, 1);

  private final UUID tenant = UUID.randomUUID();
  private final UUID usuario = UUID.randomUUID();
  private final UUID expediente = UUID.randomUUID();

  private CoactivaExpedienteRepository expedientes;
  private CoactivaParticipanteRepository participantes;
  private CoactivaAnalisisRepository analisis;
  private CoactivaDiagnosticoParser parser;
  private CoactivaDelegadoRepository delegados;
  private CoactivaSugerenciasService service;
  private CoactivaExpediente exp;

  @BeforeEach
  void preparar() {
    expedientes = mock(CoactivaExpedienteRepository.class);
    participantes = mock(CoactivaParticipanteRepository.class);
    analisis = mock(CoactivaAnalisisRepository.class);
    parser = mock(CoactivaDiagnosticoParser.class);
    delegados = mock(CoactivaDelegadoRepository.class);
    service =
        new CoactivaSugerenciasService(
            mock(AuthorizationService.class), expedientes, participantes, analisis, parser, delegados,
            mock(CoactivaEventoRepository.class));
    exp = mock(CoactivaExpediente.class);
    when(expedientes.findByIdAndTenantIdAndDeletedAtIsNull(expediente, tenant)).thenReturn(Optional.of(exp));
    when(participantes.findByTenantIdAndExpedienteIdAndDeletedAtIsNullOrderByOrdenAsc(tenant, expediente)).thenReturn(List.of());
    AuthContext.set(new AuthPrincipal(usuario, null, tenant, null));
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  private void analisisConDatos(Map<String, Object> datos) {
    CoactivaDiagnostico diag = new CoactivaDiagnostico(80, null, null, List.of(), List.of(), datos, null, "{}");
    CoactivaAnalisis a = mock(CoactivaAnalisis.class);
    when(analisis.vigentesDe(tenant, List.of(expediente))).thenReturn(List.of(a));
    when(a.getResultado()).thenReturn("{}");
    when(parser.parse("{}")).thenReturn(CoactivaDiagnosticoParser.Parse.ok(diag));
  }

  private static Notificacion n(String persona, String medio, LocalDate fecha, boolean firmada) {
    return new Notificacion(persona, medio, fecha, firmada);
  }

  private static CoactivaSugerenciasService.Sugerencia campo(CoactivaSugerenciasService.Sugerencias s, String campo) {
    return s.items().stream().filter(i -> i.campo().equals(campo)).findFirst().orElseThrow();
  }

  // --- Regla de citación por persona -----------------------------------------------------------

  @Test
  void unaSolaBoletaNoCita() {
    assertFalse(CoactivaSugerenciasService.completaCitacion(List.of(n("A", "BOLETA", D1, true))).isPresent());
  }

  @Test
  void dosBoletasValidasCitanEnLaSegunda() {
    var fin = CoactivaSugerenciasService.completaCitacion(List.of(n("A", "BOLETA", D2, true), n("A", "BOLETA", D1, true)));
    assertEquals(D2, fin.orElseThrow());
  }

  @Test
  void boletaSinFirmaOSinFechaNoCuenta() {
    var fin = CoactivaSugerenciasService.completaCitacion(
        List.of(n("A", "BOLETA", D1, true), n("A", "BOLETA", D2, false), n("A", "BOLETA", null, true)));
    assertFalse(fin.isPresent());
  }

  @Test
  void personalOCorreoCitanConSuFecha() {
    assertEquals(D1, CoactivaSugerenciasService.completaCitacion(List.of(n("A", "PERSONAL", D1, true))).orElseThrow());
    assertEquals(D3, CoactivaSugerenciasService.completaCitacion(List.of(n("A", "CORREO", D3, true))).orElseThrow());
  }

  @Test
  void citacionDelExpedienteEsLaUltimaCitadaYMarcaLosQueFaltan() {
    Map<String, String> personas = Map.of("1700000001", "TITULAR", "1700000002", "CODEUDOR");
    List<Notificacion> notis = List.of(
        n("1700000001", "PERSONAL", D1, true),
        n("1700000002", "BOLETA", D2, true));

    var c = CoactivaSugerenciasService.citacion(notis, personas);

    assertEquals(D1, c.fecha());
    assertEquals(List.of("TITULAR"), c.citados());
    assertEquals(List.of("CODEUDOR"), c.faltan());
  }

  @Test
  void citacionCompletaCuandoTodosEstanCitados() {
    Map<String, String> personas = Map.of("1700000001", "TITULAR", "1700000002", "CODEUDOR");
    List<Notificacion> notis = List.of(
        n("1700000001", "PERSONAL", D1, true),
        n("1700000002", "CORREO", D3, true));

    var c = CoactivaSugerenciasService.citacion(notis, personas);

    assertEquals(D3, c.fecha());
    assertTrue(c.faltan().isEmpty());
  }

  private static CoactivaParticipante persona(String nombre, String cedula) {
    CoactivaParticipante p = mock(CoactivaParticipante.class);
    when(p.getNombreCompleto()).thenReturn(nombre);
    when(p.getIdentificacion()).thenReturn(cedula);
    return p;
  }

  private static Map<String, Object> noti(String persona, String cedula, String medio, String fecha) {
    return Map.of("persona", persona, "identificacion", cedula, "medio", medio, "fecha", fecha, "firmada", true);
  }

  @Test
  void personaSinCedulaEnElExpedienteCoincidePorNombreConSuNotificacion() {
    var personas = CoactivaSugerenciasService.Personas.de(List.of(persona("Ballón Delgado Cinthia Marisol", null)));
    var notis = CoactivaSugerenciasService.leerNotificaciones(
        List.of(noti("BALLON DELGADO CINTHIA MARISOL", "1312729427", "PERSONAL", "2026-03-10")), personas);

    var c = CoactivaSugerenciasService.citacion(notis, personas.etiquetas());

    assertEquals(List.of("Ballón Delgado Cinthia Marisol"), c.citados());
    assertTrue(c.faltan().isEmpty());
  }

  @Test
  void personaQueNoEstaEnElExpedienteSeMuestraConSuNombreYCedula() {
    var personas = CoactivaSugerenciasService.Personas.de(List.of(persona("BALLON DELGADO CINTHIA MARISOL", "1312729427")));
    var notis = CoactivaSugerenciasService.leerNotificaciones(
        List.of(
            noti("BALLON DELGADO CINTHIA MARISOL", "1312729427", "PERSONAL", "2026-03-10"),
            noti("ALVIA DELGADO SANTA MARIBEL", "1305131854", "BOLETA", "2026-03-11")),
        personas);

    var c = CoactivaSugerenciasService.citacion(notis, personas.etiquetas());

    assertEquals(List.of("BALLON DELGADO CINTHIA MARISOL (1312729427)"), c.citados());
    assertEquals(List.of("ALVIA DELGADO SANTA MARIBEL (1305131854)"), c.faltan());
  }

  // --- Servicio --------------------------------------------------------------------------------

  @Test
  void citacionSugeridaSoloConNotificacionCompletaYEscribeLaFecha() {
    when(exp.getFechaCitacionOpi()).thenReturn(null);
    analisisConDatos(Map.of("notificaciones_opi", List.of(
        Map.of("persona", "Titular", "identificacion", "1700000001", "medio", "PERSONAL", "fecha", "2026-03-10", "firmada", true))));
    when(participantes.findByTenantIdAndExpedienteIdAndDeletedAtIsNullOrderByOrdenAsc(tenant, expediente)).thenReturn(List.of());

    var c = campo(service.sugerencias(expediente), CoactivaSugerenciasService.CAMPO_FECHA_CITACION_OPI);
    assertEquals(CoactivaSugerenciasService.ESTADO_SUGERIDO, c.estado());

    service.confirmar(expediente, CoactivaSugerenciasService.CAMPO_FECHA_CITACION_OPI, null);
    verify(exp).setFechaCitacionOpi(D1);
    verify(exp).touch(usuario);
  }

  @Test
  void valorYaEscritoNuncaSeSugiereNiSePisa() {
    analisisConDatos(Map.of("monto_credito_original", "1500.00"));
    when(exp.getMontoOriginal()).thenReturn(new BigDecimal("900.00"));

    var monto = campo(service.sugerencias(expediente), CoactivaSugerenciasService.CAMPO_MONTO_ORIGINAL);
    assertEquals(CoactivaSugerenciasService.ESTADO_YA_TIENE_VALOR, monto.estado());
    assertThrows(ApiException.class, () -> service.confirmar(expediente, CoactivaSugerenciasService.CAMPO_MONTO_ORIGINAL, null));
    verify(exp, never()).setMontoOriginal(any());
  }

  @Test
  void delegadoSinCoincidenciaExigeElegirYNuncaSeAsignaSolo() {
    analisisConDatos(Map.of("nombre_delegado", "Abg. Luis Caicedo Vivero"));
    when(exp.getDelegadoId()).thenReturn(null);
    when(delegados.findByTenantIdAndDeletedAtIsNullOrderByNombreAsc(tenant)).thenReturn(List.of());

    var d = campo(service.sugerencias(expediente), CoactivaSugerenciasService.CAMPO_DELEGADO);
    assertEquals(CoactivaSugerenciasService.ESTADO_SIN_COINCIDENCIA, d.estado());
    assertThrows(ApiException.class, () -> service.confirmar(expediente, CoactivaSugerenciasService.CAMPO_DELEGADO, null));
    verify(exp, never()).setDelegadoId(any());
  }

  @Test
  void delegadoCoincidenteSinTildesNiTitulosSeSugiere() {
    CoactivaDelegado caicedo = mock(CoactivaDelegado.class);
    when(caicedo.getNombre()).thenReturn("LUIS CAICEDO VIVERO");
    when(caicedo.getId()).thenReturn(UUID.randomUUID());
    analisisConDatos(Map.of("nombre_delegado", "Abg. Luis Caicedo Vivero"));
    when(exp.getDelegadoId()).thenReturn(null);
    when(delegados.findByTenantIdAndDeletedAtIsNullOrderByNombreAsc(tenant)).thenReturn(List.of(caicedo));

    var d = campo(service.sugerencias(expediente), CoactivaSugerenciasService.CAMPO_DELEGADO);
    assertEquals(CoactivaSugerenciasService.ESTADO_SUGERIDO, d.estado());
  }

  @Test
  void etapaSugeridaSeConfirmaSoloSiNoHayEtapaVerificada() {
    when(exp.getEtapaVerificada()).thenReturn(null);
    when(exp.getEtapaSugeridaIa()).thenReturn("MEDIDAS_CAUTELARES");
    analisisConDatos(Map.of());

    service.confirmar(expediente, CoactivaSugerenciasService.CAMPO_ETAPA, null);
    verify(exp).confirmarEtapa("MEDIDAS_CAUTELARES", usuario);
  }

  @Test
  void fechaDeProvidenciaSoloSeMuestra() {
    analisisConDatos(Map.of("fecha_providencia", "2026-01-15"));

    var f = campo(service.sugerencias(expediente), CoactivaSugerenciasService.CAMPO_FECHA_PROVIDENCIA);
    assertEquals(CoactivaSugerenciasService.ESTADO_DETECTADO, f.estado());
    assertThrows(ApiException.class, () -> service.confirmar(expediente, CoactivaSugerenciasService.CAMPO_FECHA_PROVIDENCIA, null));
  }

  @Test
  void montoEnFormatoEcuatorianoSeLee() {
    assertEquals(new BigDecimal("1234.56"), CoactivaSugerenciasService.monto("$ 1.234,56").orElseThrow());
    assertEquals(new BigDecimal("1234.56"), CoactivaSugerenciasService.monto("1234.56").orElseThrow());
    assertFalse(CoactivaSugerenciasService.monto("sin monto").isPresent());
  }

  @Test
  void expedienteDeOtroTenantNoSeVe() {
    when(expedientes.findByIdAndTenantIdAndDeletedAtIsNull(expediente, tenant)).thenReturn(Optional.empty());
    assertThrows(ApiException.class, () -> service.sugerencias(expediente));
  }
}
