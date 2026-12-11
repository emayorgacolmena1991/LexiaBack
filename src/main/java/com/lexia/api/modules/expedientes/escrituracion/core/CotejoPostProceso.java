package com.lexia.api.modules.expedientes.escrituracion.core;

import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Dictamen;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Observacion;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.util.StringUtils;

/**
 * Post-proceso del dictamen IA: evidencia literal y, si hay, observaciones de los controles JAVA.
 * Lo usan IaAnalysisService (producción) y CotejoEvalTest (evaluación), para que ambos midan lo
 * mismo.
 */
public final class CotejoPostProceso {

  private static final org.slf4j.Logger LOG =
      org.slf4j.LoggerFactory.getLogger(CotejoPostProceso.class);

  /** {@code javaObservaciones}: las que aportaron los controles JAVA (para marcar el origen). */
  public record Resultado(Dictamen dictamen, List<Observacion> javaObservaciones) {}

  private CotejoPostProceso() {}

  public static Resultado aplicar(
      UUID tenantId, Dictamen dictamen, String ocrText, List<Observacion> javaObs) {
    return aplicar(tenantId, dictamen, ocrText, javaObs, List.of());
  }

  /**
   * {@code faltantes}: obligatorios del producto sin documento (cálculo de RequisitosService). Cada
   * uno es una observación FALTANTE MEDIUM de origen JAVA, salvo que la IA ya reporte ese tipo.
   */
  public static Resultado aplicar(
      UUID tenantId,
      Dictamen dictamen,
      String ocrText,
      List<Observacion> javaObs,
      List<RequisitoAplicable> faltantes) {
    Dictamen verificado = EvidenciaCotejo.verificar(dictamen, ocrText, tenantId);
    List<Observacion> todas = new ArrayList<>();
    Set<String> tiposIa = new HashSet<>();
    for (Observacion o : verificado.observaciones()) {
      if (o == null) {
        continue;
      }
      if (esVigenciaOFormato(o)) {
        LOG.info("cotejo: observación descartada tipo={} regla={}", o.tipo(), o.regla());
        continue;
      }
      boolean faltanteAlta =
          Observacion.TIPO_FALTANTE.equalsIgnoreCase(o.tipo())
              && "HIGH".equalsIgnoreCase(o.severidad());
      todas.add(faltanteAlta ? o.conSeveridad("MEDIUM") : o);
      if (StringUtils.hasText(o.tipoDocumentoFaltante())) {
        tiposIa.add(o.tipoDocumentoFaltante().trim().toUpperCase(Locale.ROOT));
      }
    }
    List<Observacion> javaLista = new ArrayList<>(javaObs == null ? List.of() : javaObs);
    for (RequisitoAplicable r : faltantes == null ? List.<RequisitoAplicable>of() : faltantes) {
      String tipo = r.tipo().trim();
      if (tiposIa.contains(tipo.toUpperCase(Locale.ROOT))) {
        continue;
      }
      String nombre = StringUtils.hasText(r.descripcion()) ? r.descripcion() : tipo;
      javaLista.add(
          new Observacion(
              "FALTANTE_" + tipo, "MEDIUM", "Falta documento requerido: " + nombre, null, List.of(),
              tipo, "OTRA", null, null, false, Observacion.TIPO_FALTANTE));
    }
    todas.addAll(javaLista);
    String estado = estadoFinal(verificado.estado(), todas);
    return new Resultado(
        new Dictamen(estado, verificado.resumen(), todas, verificado.validaciones()),
        List.copyOf(javaLista));
  }

  /** VIGENCIA y FORMATO no son observaciones: las vigencias están en el panel. */
  private static boolean esVigenciaOFormato(Observacion o) {
    return Observacion.TIPO_VIGENCIA.equalsIgnoreCase(o.tipo())
        || Observacion.TIPO_FORMATO.equalsIgnoreCase(o.tipo());
  }

  /**
   * Sin observaciones, APPROVED. REJECTED solo si la IA lo dio y hay una observación de fondo HIGH
   * (tipo FONDO o sin tipo, p. ej. controles JAVA); en otro caso, WITH_OBSERVATIONS.
   */
  static String estadoFinal(String estadoIa, List<Observacion> observaciones) {
    if (observaciones.isEmpty()) {
      return "APPROVED";
    }
    boolean fondoAlta =
        observaciones.stream()
            .anyMatch(
                o ->
                    "HIGH".equalsIgnoreCase(o.severidad())
                        && (o.tipo() == null || Observacion.TIPO_FONDO.equalsIgnoreCase(o.tipo())));
    return fondoAlta && "REJECTED".equals(estadoIa) ? "REJECTED" : "WITH_OBSERVATIONS";
  }
}
