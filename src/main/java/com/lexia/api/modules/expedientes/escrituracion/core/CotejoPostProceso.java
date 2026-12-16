package com.lexia.api.modules.expedientes.escrituracion.core;

import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Dictamen;
import com.lexia.api.modules.expedientes.requisitos.RequisitosService.RequisitoAplicable;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Observacion;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.util.StringUtils;

/**
 * Post-proceso del dictamen IA: evidencia literal y, si hay, observaciones de los controles JAVA.
 * Lo usan IaAnalysisService (producción) y CotejoEvalTest (evaluación), para que ambos midan lo
 * mismo.
 */
public final class CotejoPostProceso {

  private static final org.slf4j.Logger LOG =
      org.slf4j.LoggerFactory.getLogger(CotejoPostProceso.class);

  private static final Pattern NUMERO_BUSCADO = Pattern.compile("número buscado (\\d+)");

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
    return aplicar(tenantId, dictamen, ocrText, javaObs, faltantes, Map.of());
  }

  /** {@code evidencias}: clave {@code TIPO|comparecienteId} → evidencia de un faltante por persona. */
  public static Resultado aplicar(
      UUID tenantId,
      Dictamen dictamen,
      String ocrText,
      List<Observacion> javaObs,
      List<RequisitoAplicable> faltantes,
      Map<String, String> evidencias) {
    Dictamen verificado = EvidenciaCotejo.verificar(dictamen, ocrText, tenantId);
    List<RequisitoAplicable> reqs = faltantes == null ? List.of() : faltantes;
    List<Observacion> javaLista = new ArrayList<>(javaObs == null ? List.of() : javaObs);
    for (RequisitoAplicable r : reqs) {
      String tipo = r.tipo().trim();
      String nombre = StringUtils.hasText(r.descripcion()) ? r.descripcion() : tipo;
      // Faltante por persona: su evidencia dice qué número se buscó y revisa el caso.
      boolean porPersona = r.comparecienteId() != null;
      javaLista.add(
          new Observacion(
              "FALTANTE_" + tipo, "MEDIUM", "Falta documento requerido: " + nombre, null, List.of(),
              tipo, "OTRA",
              porPersona ? evidencias.get(tipo.toUpperCase(Locale.ROOT) + "|" + r.comparecienteId()) : null,
              null, porPersona, Observacion.TIPO_FALTANTE));
    }
    List<Observacion> todas = new ArrayList<>();
    int descartadas = 0;
    for (Observacion o : verificado.observaciones()) {
      if (o == null) {
        continue;
      }
      if (esVigenciaOFormato(o)) {
        LOG.info("cotejo: observación descartada tipo={} regla={}", o.tipo(), o.regla());
        continue;
      }
      if (Observacion.TIPO_FALTANTE.equalsIgnoreCase(o.tipo()) && cubreJava(o, reqs, evidencias)) {
        descartadas++;
        continue;
      }
      boolean faltanteAlta =
          Observacion.TIPO_FALTANTE.equalsIgnoreCase(o.tipo())
              && "HIGH".equalsIgnoreCase(o.severidad());
      todas.add(faltanteAlta ? o.conSeveridad("MEDIUM") : o);
    }
    if (descartadas > 0) {
      LOG.info("cotejo: faltantes de la IA descartadas por coincidir con Java={}", descartadas);
    }
    todas.addAll(javaLista);
    String estado = estadoFinal(verificado.estado(), todas);
    return new Resultado(
        new Dictamen(estado, verificado.resumen(), todas, verificado.validaciones()),
        List.copyOf(javaLista));
  }

  /**
   * Faltante de la IA que Java ya reporta: mismo tipo y, si es por persona, el número buscado aparece
   * en el texto de la IA (dígitos, con o sin separadores).
   */
  private static boolean cubreJava(
      Observacion o, List<RequisitoAplicable> reqs, Map<String, String> evidencias) {
    if (!StringUtils.hasText(o.tipoDocumentoFaltante())) {
      return false;
    }
    String tipoIa = o.tipoDocumentoFaltante().trim().toUpperCase(Locale.ROOT);
    String digitosIa =
        ((o.mensaje() == null ? "" : o.mensaje()) + " " + (o.evidencia() == null ? "" : o.evidencia()))
            .replaceAll("\\D", "");
    for (RequisitoAplicable r : reqs) {
      if (!tipoIa.equals(r.tipo().trim().toUpperCase(Locale.ROOT))) {
        continue;
      }
      if (r.comparecienteId() == null) {
        return true;
      }
      Matcher m = NUMERO_BUSCADO.matcher(
          String.valueOf(evidencias.get(tipoIa + "|" + r.comparecienteId())));
      if (m.find() && digitosIa.contains(m.group(1))) {
        return true;
      }
    }
    return false;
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
