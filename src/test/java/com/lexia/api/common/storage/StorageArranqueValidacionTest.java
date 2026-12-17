package com.lexia.api.common.storage;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.springframework.mock.env.MockEnvironment;

class StorageArranqueValidacionTest {

  @Test
  void produccionConProviderLocalFalla() {
    MockEnvironment entorno = new MockEnvironment().withProperty("lexia.storage.provider", "local");
    entorno.setActiveProfiles("production");

    IllegalStateException error =
        assertThrows(
            IllegalStateException.class, () -> StorageArranqueValidacion.validar(entorno));
    assertTrue(error.getMessage().contains("provider='local'"));
    assertTrue(error.getMessage().contains("LEXIA_STORAGE_ALLOW_LOCAL"));
  }

  @Test
  void stagingSinProviderConfiguradoFalla() {
    MockEnvironment entorno = new MockEnvironment();
    entorno.setActiveProfiles("staging");

    assertThrows(IllegalStateException.class, () -> StorageArranqueValidacion.validar(entorno));
  }

  @Test
  void produccionConB2Pasa() {
    MockEnvironment entorno =
        new MockEnvironment().withProperty("lexia.storage.provider", "b2");
    entorno.setActiveProfiles("production");

    assertDoesNotThrow(() -> StorageArranqueValidacion.validar(entorno));
  }

  @Test
  void produccionLocalConAllowLocalPasaConWarn() {
    MockEnvironment entorno =
        new MockEnvironment()
            .withProperty("lexia.storage.provider", "local")
            .withProperty("LEXIA_STORAGE_ALLOW_LOCAL", "true");
    entorno.setActiveProfiles("production");
    Logger log = (Logger) LoggerFactory.getLogger(StorageArranqueValidacion.class);
    ListAppender<ILoggingEvent> eventos = new ListAppender<>();
    eventos.start();
    log.addAppender(eventos);
    try {
      assertDoesNotThrow(() -> StorageArranqueValidacion.validar(entorno));
      assertTrue(eventos.list.stream().anyMatch(e -> e.getLevel() == Level.WARN));
    } finally {
      log.detachAppender(eventos);
    }
  }

  @Test
  void sinPerfilProductivoNoValidaNada() {
    MockEnvironment entorno = new MockEnvironment();
    entorno.setActiveProfiles("dev");

    assertDoesNotThrow(() -> StorageArranqueValidacion.validar(entorno));
  }
}
