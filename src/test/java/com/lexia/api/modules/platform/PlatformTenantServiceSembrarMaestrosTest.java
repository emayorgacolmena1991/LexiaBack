package com.lexia.api.modules.platform;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;


import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.jdbc.core.JdbcTemplate;

class PlatformTenantServiceSembrarMaestrosTest {

  @Test
  void altaLlamaSeedMaestrosYLuegoReglasDeCotejoConElTenantNuevo() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    UUID tenant = UUID.randomUUID();

    PlatformTenantService.sembrarMaestros(jdbc, tenant);

    InOrder orden = inOrder(jdbc);
    orden
        .verify(jdbc)
        .queryForObject("SELECT app.seed_tenant_masters(?)", Integer.class, tenant);
    orden
        .verify(jdbc)
        .queryForObject("SELECT app.seed_regla_cotejo(?)", Integer.class, tenant);
    verifyNoMoreInteractions(jdbc);
  }

  @Test
  void falloDelSeedDeReglasPropagaParaQueLaTransaccionHagaRollback() {
    JdbcTemplate jdbc = mock(JdbcTemplate.class);
    UUID tenant = UUID.randomUUID();
    when(jdbc.queryForObject(eq("SELECT app.seed_regla_cotejo(?)"), eq(Integer.class), any()))
        .thenThrow(new IllegalStateException("seed_regla_cotejo falló"));

    try {
      PlatformTenantService.sembrarMaestros(jdbc, tenant);
      throw new AssertionError("debía propagar la excepción");
    } catch (IllegalStateException esperada) {
      verify(jdbc)
          .queryForObject("SELECT app.seed_tenant_masters(?)", Integer.class, tenant);
    }
  }
}
