package com.lexia.api.modules.expedientes.coactivas.oficios;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

/**
 * Columnas P-AC de BASE GENERAL desde los oficios de cada juicio. Si un juicio tiene varios oficios
 * del mismo grupo, va el más reciente (fecha de envío, luego de oficio, luego número). Los
 * levantamientos no cuentan: las columnas son de solicitud de retención, prohibición o gravamen.
 */
@Component
public class CoactivaOficioInforme {

  // Índices de columna (0 = A) del Excel del banco.
  public static final int COL_SB = 15; // P, Q, R
  public static final int COL_SEPS = 18; // S, T, U
  public static final int COL_TRANSITO = 21; // V, W, X, Y
  public static final int COL_RP = 25; // Z, AA, AB, AC

  /**
   * Valores por columna y las columnas que salen de un vínculo SUGERIDO (sin confirmar), que el Excel
   * pinta como las sugerencias de la IA.
   */
  public record Columnas(Map<Integer, Object> valores, Set<Integer> sugeridas) {}

  private final CoactivaOficioRepository oficios;
  private final CoactivaOficioExpedienteRepository vinculos;

  public CoactivaOficioInforme(CoactivaOficioRepository oficios, CoactivaOficioExpedienteRepository vinculos) {
    this.oficios = oficios;
    this.vinculos = vinculos;
  }

  /** {@code hasta}: fin del mes del informe; null = hoy (no se filtra). */
  public Map<UUID, Columnas> columnas(UUID tenantId, Collection<UUID> expedienteIds, LocalDate hasta) {
    if (expedienteIds.isEmpty()) {
      return Map.of();
    }
    List<CoactivaOficioExpediente> vs = new ArrayList<>();
    List<UUID> ids = new ArrayList<>(expedienteIds);
    for (int i = 0; i < ids.size(); i += 1000) {
      vs.addAll(vinculos.findByTenantIdAndExpedienteIdIn(tenantId, ids.subList(i, Math.min(i + 1000, ids.size()))));
    }
    if (vs.isEmpty()) {
      return Map.of();
    }
    Map<UUID, CoactivaOficio> porId =
        oficios.findByTenantIdAndIdInAndDeletedAtIsNull(tenantId, vs.stream().map(CoactivaOficioExpediente::getOficioId).collect(Collectors.toSet()))
            .stream()
            .collect(Collectors.toMap(CoactivaOficio::getId, Function.identity()));
    Map<UUID, List<Vinculo>> porExpediente = new HashMap<>();
    for (CoactivaOficioExpediente v : vs) {
      CoactivaOficio o = porId.get(v.getOficioId());
      if (o != null && (hasta == null || !fechaReferencia(o).isAfter(hasta))) {
        porExpediente.computeIfAbsent(v.getExpedienteId(), k -> new ArrayList<>()).add(new Vinculo(o, v.sugerido()));
      }
    }
    Map<UUID, Columnas> resultado = new LinkedHashMap<>();
    porExpediente.forEach((exp, lista) -> {
      Columnas c = columnas(lista);
      if (!c.valores().isEmpty()) {
        resultado.put(exp, c);
      }
    });
    return resultado;
  }

  record Vinculo(CoactivaOficio oficio, boolean sugerido) {}

  static Columnas columnas(List<Vinculo> lista) {
    Map<Integer, Object> valores = new LinkedHashMap<>();
    Set<Integer> sugeridas = new LinkedHashSet<>();
    reciente(lista, o -> "SB".equals(o.getTipo()))
        .ifPresent(v -> poner(valores, sugeridas, v, COL_SB, v.oficio().getNumeroNormalizado(), v.oficio().getFechaEnvio(), v.oficio().getNroTramite()));
    reciente(lista, o -> "SEPS".equals(o.getTipo()))
        .ifPresent(v -> poner(valores, sugeridas, v, COL_SEPS, v.oficio().getNumeroNormalizado(), v.oficio().getFechaEnvio(), v.oficio().getNroTramite()));
    reciente(lista, o -> CoactivaOficio.TRANSITO.contains(o.getTipo()))
        .ifPresent(v -> poner(valores, sugeridas, v, COL_TRANSITO, v.oficio().getNumeroNormalizado(), v.oficio().getFechaEnvio(),
            v.oficio().getRespuestaNumero(), v.oficio().getRespuestaFecha()));
    // Registro de la Propiedad: por ahora solo EBI dirigidos al registrador (AB/AC se llenan a mano).
    reciente(lista, CoactivaOficioInforme::alRegistro)
        .ifPresent(v -> poner(valores, sugeridas, v, COL_RP, v.oficio().getNumeroNormalizado(), v.oficio().getFechaEnvio(),
            v.oficio().getRespuestaNumero(), v.oficio().getRespuestaFecha()));
    return new Columnas(valores, sugeridas);
  }

  static boolean alRegistro(CoactivaOficio o) {
    if (!"EBI".equals(o.getTipo()) || o.getEntidadDestino() == null) {
      return false;
    }
    String e = CoactivaOficioExcel.normal(o.getEntidadDestino());
    return e.contains("REGISTR") && e.contains("PROPIEDAD");
  }

  private static java.util.Optional<Vinculo> reciente(List<Vinculo> lista, java.util.function.Predicate<CoactivaOficio> filtro) {
    return lista.stream()
        .filter(v -> !v.oficio().esLevantamiento() && filtro.test(v.oficio()))
        // Confirmado antes que sugerido; después el más reciente.
        .max(Comparator.<Vinculo, Boolean>comparing(v -> !v.sugerido())
            .thenComparing(v -> fechaReferencia(v.oficio()))
            .thenComparing(v -> v.oficio().getAnio())
            .thenComparing(v -> v.oficio().getSecuencial()));
  }

  /** Fecha con la que se ordena y se corta por mes: envío, oficio, providencia o el inicio del año. */
  static LocalDate fechaReferencia(CoactivaOficio o) {
    return Objects.requireNonNullElse(
        o.getFechaEnvio() != null ? o.getFechaEnvio() : o.getFechaOficio() != null ? o.getFechaOficio() : o.getFechaProvidencia(),
        LocalDate.of(o.getAnio(), 1, 1));
  }

  private static void poner(Map<Integer, Object> valores, Set<Integer> sugeridas, Vinculo v, int desde, Object... datos) {
    for (int i = 0; i < datos.length; i++) {
      if (datos[i] != null) {
        valores.put(desde + i, datos[i]);
        if (v.sugerido()) {
          sugeridas.add(desde + i);
        }
      }
    }
  }
}
