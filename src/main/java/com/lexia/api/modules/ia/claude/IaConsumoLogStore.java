package com.lexia.api.modules.ia.claude;

import jakarta.persistence.EntityManager;
import java.util.UUID;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Escribe una fila por llamada a Claude en {@code app.ia_log_consumo}. */
@Repository
public class IaConsumoLogStore {

  private final EntityManager entityManager;

  public IaConsumoLogStore(EntityManager entityManager) {
    this.entityManager = entityManager;
  }

  /**
   * Transacción propia: un fallo al registrar no debe contaminar la transacción de quien llama.
   * El costo se deja en 0; se calcula después a partir de los tokens.
   */
  @Transactional(propagation = Propagation.REQUIRES_NEW)
  public void guardar(UUID tenantId, IaConsumoRegistro r, long tiempoMs) {
    entityManager
        .createNativeQuery(
            """
            INSERT INTO app.ia_log_consumo (
              id, tenant_id, expediente_id, modelo_usado, prompt_tokens, completion_tokens,
              costo_estimado, tiempo_respuesta_ms, etapa, cache_creacion_tokens, cache_lectura_tokens)
            VALUES (:id, :tenant, NULL, :modelo, :pt, :ct, 0, :ms, :etapa, :cc, :cl)
            """)
        .setParameter("id", UUID.randomUUID())
        .setParameter("tenant", tenantId)
        .setParameter("modelo", truncar(r.modelo(), 80))
        .setParameter("pt", r.promptTokens())
        .setParameter("ct", r.completionTokens())
        .setParameter("ms", tiempoMs)
        .setParameter("etapa", r.etapa())
        .setParameter("cc", r.cacheCreacionTokens())
        .setParameter("cl", r.cacheLecturaTokens())
        .executeUpdate();
  }

  private static String truncar(String s, int max) {
    return s.length() > max ? s.substring(0, max) : s;
  }
}
