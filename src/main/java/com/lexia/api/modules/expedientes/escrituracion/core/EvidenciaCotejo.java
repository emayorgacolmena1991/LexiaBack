package com.lexia.api.modules.expedientes.escrituracion.core;

import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Dictamen;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.Observacion;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.util.StringUtils;

/**
 * Fase 3: comprueba que la evidencia de cada observación aparece en el OCR de su documento. Una
 * observación sin evidencia verificable no se descarta: se marca para revisión. No registra texto
 * del OCR ni de la evidencia (solo ids y códigos).
 */
final class EvidenciaCotejo {

  private static final Logger LOG = LoggerFactory.getLogger(EvidenciaCotejo.class);
  private static final Pattern DOCUMENTO =
      Pattern.compile("<documento id=\"([^\"]*)\"[^>]*>(.*?)</documento>", Pattern.DOTALL);
  private static final Pattern NO_ALFANUMERICO = Pattern.compile("[^\\p{L}\\p{Nd}]+");

  private EvidenciaCotejo() {}

  static Dictamen verificar(Dictamen dictamen, String ocrMarcado, UUID tenantId) {
    if (dictamen == null || dictamen.observaciones().isEmpty()) {
      return dictamen;
    }
    Map<String, String> textos = textosPorDocumento(ocrMarcado);
    List<Observacion> out = new ArrayList<>();
    for (Observacion o : dictamen.observaciones()) {
      if (o != null && !evidenciaEnDocumento(o, textos)) {
        LOG.warn(
            "cotejo: evidencia no verificada tenant={} documentoId={} regla={}",
            tenantId,
            o.documentoId(),
            o.regla());
        out.add(o.marcarRevision());
      } else {
        out.add(o);
      }
    }
    return new Dictamen(dictamen.estado(), dictamen.resumen(), out, dictamen.validaciones());
  }

  static boolean evidenciaEnDocumento(Observacion o, Map<String, String> textos) {
    if (!StringUtils.hasText(o.evidencia()) || !StringUtils.hasText(o.documentoId())) {
      return false;
    }
    String texto = textos.get(o.documentoId().trim());
    if (texto == null) {
      return false;
    }
    String evidencia = normalizar(o.evidencia());
    return !evidencia.isEmpty() && normalizar(texto).contains(evidencia);
  }

  static Map<String, String> textosPorDocumento(String marcado) {
    Map<String, String> out = new HashMap<>();
    if (!StringUtils.hasText(marcado)) {
      return out;
    }
    Matcher m = DOCUMENTO.matcher(marcado);
    while (m.find()) {
      out.merge(m.group(1).trim(), m.group(2), (a, b) -> a + "\n" + b);
    }
    return out;
  }

  static String normalizar(String texto) {
    String sinTildes = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    String limpio = NO_ALFANUMERICO.matcher(sinTildes.toLowerCase(Locale.ROOT)).replaceAll(" ");
    return limpio.trim();
  }
}
