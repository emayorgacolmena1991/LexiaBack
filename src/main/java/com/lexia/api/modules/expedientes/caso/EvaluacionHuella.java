package com.lexia.api.modules.expedientes.caso;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Huella de lo que alimenta la evaluación de un caso. La huella viene de la base de datos (en
 * HuellaCasoConsulta) y es la que decide: si es igual a la guardada, el GET no reevalúa. La caché
 * por instancia solo evita la comparación con la base; {@link #invalidar} es una optimización.
 */
@Component
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class EvaluacionHuella {

  static final ZoneId ZONA = ZoneId.of("America/Guayaquil");
  static final Duration TTL = Duration.ofHours(24);
  static final int MAX_ENTRADAS = 5_000;

  private record Clave(UUID tenantId, UUID caseId) {}

  private record Entrada(String huella, Instant expira) {}

  private final HuellaCasoConsulta consulta;
  private final Clock reloj;
  private final Map<Clave, Entrada> cache = new ConcurrentHashMap<>();

  @Autowired
  public EvaluacionHuella(HuellaCasoConsulta consulta) {
    this(consulta, Clock.systemUTC());
  }

  EvaluacionHuella(HuellaCasoConsulta consulta, Clock reloj) {
    this.consulta = consulta;
    this.reloj = reloj;
  }

  /** Huella actual del caso: consulta en base más el día en America/Guayaquil. */
  public String calcular(UUID tenantId, UUID caseId, UUID processDefinitionId) {
    return consulta.calcular(tenantId, caseId, processDefinitionId)
        + "|"
        + LocalDate.now(reloj.withZone(ZONA));
  }

  public boolean vigente(UUID tenantId, UUID caseId, String huella) {
    Entrada entrada = cache.get(new Clave(tenantId, caseId));
    return entrada != null
        && entrada.huella().equals(huella)
        && entrada.expira().isAfter(reloj.instant());
  }

  public void guardar(UUID tenantId, UUID caseId, String huella) {
    if (cache.size() >= MAX_ENTRADAS) {
      limpiar();
    }
    cache.put(new Clave(tenantId, caseId), new Entrada(huella, reloj.instant().plus(TTL)));
  }

  /** Optimización: fuerza la próxima apertura a evaluar en esta instancia. */
  public void invalidar(UUID tenantId, UUID caseId) {
    cache.remove(new Clave(tenantId, caseId));
  }

  private void limpiar() {
    Instant ahora = reloj.instant();
    cache.values().removeIf(entrada -> !entrada.expira().isAfter(ahora));
    if (cache.size() >= MAX_ENTRADAS) {
      cache.clear();
    }
  }
}
