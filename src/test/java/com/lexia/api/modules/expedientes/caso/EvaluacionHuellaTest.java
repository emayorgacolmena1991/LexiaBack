package com.lexia.api.modules.expedientes.caso;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

class EvaluacionHuellaTest {

  private static final UUID TENANT = UUID.fromString("b1000000-0000-7000-8000-000000000001");
  private static final UUID OTRO_TENANT = UUID.fromString("b2000000-0000-7000-8000-000000000002");
  private static final UUID CASO = UUID.fromString("c1000000-0000-7000-8000-000000000001");
  private static final UUID PROCESO = UUID.fromString("f4000000-0000-7000-8000-000000000001");
  private static final String PARTES_A = "2026-12-01|u1|d1|v1|e1|w1|s1|o1|p1|st1|g1|x1|vd1|rd1|gd1";
  private static final String PARTES_B = "2026-12-01|u1|d2|v1|e1|w1|s1|o1|p1|st1|g1|x1|vd1|rd1|gd1";

  private RelojMovil reloj;
  private HuellaCasoConsulta consulta;
  private EvaluacionHuella huella;

  @BeforeEach
  void setUp() {
    reloj = new RelojMovil(Instant.parse("2026-12-08T12:00:00Z"));
    consulta = mock(HuellaCasoConsulta.class);
    when(consulta.calcular(any(), any(), any())).thenReturn(PARTES_A);
    huella = new EvaluacionHuella(consulta, reloj);
  }

  @Test
  void sinCambiosLaHuellaSigueVigente() {
    String h = huella.calcular(TENANT, CASO, PROCESO);
    huella.guardar(TENANT, CASO, h);

    assertTrue(huella.vigente(TENANT, CASO, huella.calcular(TENANT, CASO, PROCESO)));
  }

  @Test
  void cambioEnLosDatosCambiaLaHuella() {
    String antes = huella.calcular(TENANT, CASO, PROCESO);
    huella.guardar(TENANT, CASO, antes);
    when(consulta.calcular(any(), any(), any())).thenReturn(PARTES_B);

    String despues = huella.calcular(TENANT, CASO, PROCESO);

    assertNotEquals(antes, despues);
    assertFalse(huella.vigente(TENANT, CASO, despues));
  }

  @Test
  void invalidarFuerzaEvaluacion() {
    String h = huella.calcular(TENANT, CASO, PROCESO);
    huella.guardar(TENANT, CASO, h);

    huella.invalidar(TENANT, CASO);

    assertFalse(huella.vigente(TENANT, CASO, h));
  }

  @Test
  void otroTenantNoComparteLaHuellaDelMismoCaso() {
    String h = huella.calcular(TENANT, CASO, PROCESO);
    huella.guardar(TENANT, CASO, h);

    assertFalse(huella.vigente(OTRO_TENANT, CASO, h));
  }

  @Test
  void cambioDeDiaEnGuayaquilCambiaLaHuella() {
    // 2026-12-08 07:00 en Guayaquil.
    String hoy = huella.calcular(TENANT, CASO, PROCESO);
    huella.guardar(TENANT, CASO, hoy);

    reloj.avanzar(Duration.ofHours(24));
    String manana = huella.calcular(TENANT, CASO, PROCESO);

    assertNotEquals(hoy, manana);
    assertFalse(huella.vigente(TENANT, CASO, manana));
  }

  @Test
  void expiraTrasLas24Horas() {
    String h = huella.calcular(TENANT, CASO, PROCESO);
    huella.guardar(TENANT, CASO, h);

    reloj.avanzar(EvaluacionHuella.TTL.plusSeconds(1));

    assertFalse(huella.vigente(TENANT, CASO, h));
  }

  @Test
  void mismosDatosMismaHuellaDentroDelMismoDia() {
    assertEquals(
        huella.calcular(TENANT, CASO, PROCESO), huella.calcular(TENANT, CASO, PROCESO));
  }

  @Test
  void laConsultaCorreEnTransaccionPropiaNueva() throws NoSuchMethodException {
    Method metodo =
        HuellaCasoConsulta.class.getMethod("calcular", UUID.class, UUID.class, UUID.class);
    Transactional tx = metodo.getAnnotation(Transactional.class);

    assertEquals(Propagation.REQUIRES_NEW, tx.propagation());
    assertTrue(tx.readOnly());
  }

  /** Reloj cuyo instante se puede adelantar en el test. */
  static final class RelojMovil extends Clock {
    private Instant ahora;

    RelojMovil(Instant ahora) {
      this.ahora = ahora;
    }

    void avanzar(Duration d) {
      ahora = ahora.plus(d);
    }

    @Override
    public ZoneId getZone() {
      return ZoneId.of("UTC");
    }

    @Override
    public Clock withZone(ZoneId zona) {
      RelojMovil origen = this;
      return new Clock() {
        @Override
        public ZoneId getZone() {
          return zona;
        }

        @Override
        public Clock withZone(ZoneId otra) {
          return origen.withZone(otra);
        }

        @Override
        public Instant instant() {
          return origen.instant();
        }
      };
    }

    @Override
    public Instant instant() {
      return ahora;
    }
  }
}
