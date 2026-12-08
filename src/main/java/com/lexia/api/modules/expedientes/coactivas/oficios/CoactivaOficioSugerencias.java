package com.lexia.api.modules.expedientes.coactivas.oficios;

import com.lexia.api.modules.expedientes.coactivas.CoactivaFechaTexto;
import com.lexia.api.modules.expedientes.coactivas.CoactivaTexto;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaMedida;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaMedidaRepository;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteRepository;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisis;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisisRepository;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnostico;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnosticoParser;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Juicios candidatos para un oficio que se pidió por fecha de providencia (SB, SEPS, tránsito, MDT):
 * expedientes de la misma unidad que la sucursal del oficio con una medida registrada en esa fecha
 * ({@code coactiva_medida}) o, si no, con esa {@code fecha_providencia} en el análisis de IA vigente.
 * Son sugerencias: la abogada confirma.
 */
@Component
public class CoactivaOficioSugerencias {

  /** Lotes para leer los análisis: la consulta lleva una lista IN. */
  private static final int LOTE = 500;

  public record Pedido(String oficinaCodigo, LocalDate fecha) {}

  public record Candidato(UUID expedienteId, String motivo) {}

  private final CoactivaOficioRepository oficios;
  private final CoactivaExpedienteRepository expedientes;
  private final CoactivaMedidaRepository medidas;
  private final CoactivaAnalisisRepository analisis;
  private final CoactivaDiagnosticoParser parser;

  public CoactivaOficioSugerencias(
      CoactivaOficioRepository oficios,
      CoactivaExpedienteRepository expedientes,
      CoactivaMedidaRepository medidas,
      CoactivaAnalisisRepository analisis,
      CoactivaDiagnosticoParser parser) {
    this.oficios = oficios;
    this.expedientes = expedientes;
    this.medidas = medidas;
    this.analisis = analisis;
    this.parser = parser;
  }

  public Map<Pedido, List<Candidato>> buscar(UUID tenantId, Collection<Pedido> pedidos) {
    Map<Pedido, List<Candidato>> resultado = new LinkedHashMap<>();
    List<Pedido> validos = pedidos.stream().filter(p -> p.oficinaCodigo() != null && p.fecha() != null).distinct().toList();
    if (validos.isEmpty()) {
      return resultado;
    }
    Map<String, Set<String>> grupo = new HashMap<>();
    Set<String> codigos = new LinkedHashSet<>();
    for (Pedido p : validos) {
      Set<String> g = grupo.computeIfAbsent(p.oficinaCodigo(), o -> new LinkedHashSet<>(oficios.oficinasDeLaUnidad(tenantId, o)));
      codigos.addAll(g);
    }
    Map<UUID, String> oficinaDe = new HashMap<>();
    for (CoactivaExpediente e : expedientes.findByTenantIdAndOficinaCodigoInAndDeletedAtIsNull(tenantId, codigos)) {
      oficinaDe.put(e.getId(), e.getOficinaCodigo());
    }
    Set<LocalDate> fechas = new HashSet<>();
    validos.forEach(p -> fechas.add(p.fecha()));

    Map<LocalDate, Set<UUID>> porMedida = new HashMap<>();
    for (CoactivaMedida m : medidas.findByTenantIdAndFechaIn(tenantId, fechas)) {
      if (oficinaDe.containsKey(m.getExpedienteId())) {
        porMedida.computeIfAbsent(m.getFecha(), f -> new LinkedHashSet<>()).add(m.getExpedienteId());
      }
    }
    Map<LocalDate, Set<UUID>> porIa = fechasIa(tenantId, oficinaDe.keySet(), fechas);

    for (Pedido p : validos) {
      Set<String> g = grupo.get(p.oficinaCodigo());
      List<Candidato> lista = new ArrayList<>();
      Set<UUID> vistos = new HashSet<>();
      for (UUID id : porMedida.getOrDefault(p.fecha(), Set.of())) {
        if (g.contains(oficinaDe.get(id)) && vistos.add(id)) {
          lista.add(new Candidato(id, CoactivaOficioExpediente.POR_FECHA_MEDIDA));
        }
      }
      for (UUID id : porIa.getOrDefault(p.fecha(), Set.of())) {
        if (g.contains(oficinaDe.get(id)) && vistos.add(id)) {
          lista.add(new Candidato(id, CoactivaOficioExpediente.POR_FECHA_IA));
        }
      }
      resultado.put(p, lista);
    }
    return resultado;
  }

  /**
   * Cédula del deudor principal que la IA leyó en el análisis vigente ({@code cedula_deudor_principal_1}),
   * por expediente. Solo lectura: no toca el participante del expediente.
   */
  public Map<UUID, String> cedulasIa(UUID tenantId, Collection<UUID> ids) {
    Map<UUID, String> mapa = new HashMap<>();
    List<UUID> lista = new ArrayList<>(ids);
    for (int i = 0; i < lista.size(); i += LOTE) {
      for (CoactivaAnalisis a : analisis.vigentesDe(tenantId, lista.subList(i, Math.min(i + LOTE, lista.size())))) {
        CoactivaDiagnostico d = parser.parse(a.getResultado()).diagnostico();
        if (d == null || d.datosExtraidos() == null) {
          continue;
        }
        Object valor = d.datosExtraidos().get("cedula_deudor_principal_1");
        String cedula = valor == null ? null : CoactivaTexto.normalizarIdentificacion(valor.toString());
        if (cedula != null) {
          mapa.putIfAbsent(a.getExpedienteId(), cedula);
        }
      }
    }
    return mapa;
  }

  /** {@code fecha_providencia} del análisis vigente, solo de las fechas pedidas. */
  private Map<LocalDate, Set<UUID>> fechasIa(UUID tenantId, Collection<UUID> ids, Set<LocalDate> fechas) {
    Map<LocalDate, Set<UUID>> mapa = new HashMap<>();
    List<UUID> lista = new ArrayList<>(ids);
    for (int i = 0; i < lista.size(); i += LOTE) {
      for (CoactivaAnalisis a : analisis.vigentesDe(tenantId, lista.subList(i, Math.min(i + LOTE, lista.size())))) {
        CoactivaDiagnostico d = parser.parse(a.getResultado()).diagnostico();
        if (d == null || d.datosExtraidos() == null) {
          continue;
        }
        Object valor = d.datosExtraidos().get("fecha_providencia");
        CoactivaFechaTexto.interpretar(valor)
            .filter(fechas::contains)
            .ifPresent(f -> mapa.computeIfAbsent(f, k -> new LinkedHashSet<>()).add(a.getExpedienteId()));
      }
    }
    return mapa;
  }
}
