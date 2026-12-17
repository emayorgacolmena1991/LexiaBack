package com.lexia.api.common.storage;

import jakarta.annotation.PostConstruct;
import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.stereotype.Component;

/**
 * Producción y staging deben usar B2: si no, el arranque falla. Única excepción explícita:
 * LEXIA_STORAGE_ALLOW_LOCAL=true (sin valor por defecto en yml).
 */
@Component
public class StorageArranqueValidacion {

  private static final Logger LOG = LoggerFactory.getLogger(StorageArranqueValidacion.class);
  private static final Profiles PRODUCTIVO = Profiles.of("production", "staging");

  private final Environment entorno;

  public StorageArranqueValidacion(Environment entorno) {
    this.entorno = entorno;
  }

  @PostConstruct
  void validar() {
    validar(entorno);
  }

  static void validar(Environment entorno) {
    if (!entorno.acceptsProfiles(PRODUCTIVO)) {
      return;
    }
    String proveedor =
        entorno.getProperty("lexia.storage.provider", "local").trim().toLowerCase(Locale.ROOT);
    if ("b2".equals(proveedor)) {
      return;
    }
    if (entorno.getProperty("LEXIA_STORAGE_ALLOW_LOCAL", Boolean.class, false)) {
      LOG.warn(
          "Storage '{}' en perfil productivo permitido por LEXIA_STORAGE_ALLOW_LOCAL=true. No usar en producción real.",
          proveedor);
      return;
    }
    throw new IllegalStateException(
        "Almacenamiento mal configurado: perfil productivo con lexia.storage.provider='"
            + proveedor
            + "'. Debe ser 'b2' (LEXIA_STORAGE_PROVIDER=b2). Solo para pruebas locales: LEXIA_STORAGE_ALLOW_LOCAL=true.");
  }
}
