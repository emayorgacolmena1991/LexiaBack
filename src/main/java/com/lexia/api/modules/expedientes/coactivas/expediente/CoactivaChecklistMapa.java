package com.lexia.api.modules.expedientes.coactivas.expediente;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Ítems del checklist de Actuación y los tipos de documento que la IA identifica para cada uno.
 *
 * <p>Única fuente de la equivalencia: la usan el checklist del expediente y el informe. Un ítem sin
 * tipos de IA (vacío) no tiene equivalencia clara en el prompt de diagnóstico: queda fuera del atajo
 * y solo se valida a mano. No añadir equivalencias adivinadas.
 */
public final class CoactivaChecklistMapa {

  public record Item(String codigo, String etiqueta, Set<String> tiposIa) {

    /** Detectado si la IA identificó (presente) todos los tipos del ítem. */
    public boolean detectadoPor(Collection<String> presentes) {
      return !tiposIa.isEmpty() && presentes.containsAll(tiposIa);
    }

    /** El atajo solo aplica a ítems con equivalencia clara. */
    public boolean tieneEquivalencia() {
      return !tiposIa.isEmpty();
    }
  }

  public static final List<Item> ITEMS =
      List.of(
          new Item("EXPEDIENTE_ESCANEADO", "Pagaré y liquidación previa", Set.of("PAGARE", "LIQUIDACION_PREVIA")),
          new Item("RAZON_NOTIFICACION", "Razones de notificación", Set.of("RAZON_NOTIFICACION")),
          new Item("LIQUIDACION", "Liquidación actualizada", Set.of("LIQUIDACION_ACTUALIZADA")),
          new Item("RESPUESTA_ENTIDAD", "Respuesta entidades (SuperBancos / SEPS)", Set.of()));

  private CoactivaChecklistMapa() {}

  public static Optional<Item> porCodigo(String codigo) {
    return ITEMS.stream().filter(i -> i.codigo().equals(codigo)).findFirst();
  }
}
