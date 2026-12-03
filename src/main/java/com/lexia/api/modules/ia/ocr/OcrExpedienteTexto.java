package com.lexia.api.modules.ia.ocr;

import com.lexia.api.modules.expedientes.documentos.LegalDocument;
import com.lexia.api.modules.ia.ocr.OcrSessionCacheService.OcrFileResult;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.util.StringUtils;

/**
 * Une el texto OCR ya extraído por archivo. No fusiona PDFs.
 * Cada archivo sigue siendo un {@code <documento id="...">} dentro del payload a Claude.
 * Los tipos {@link LegalDocument#esSoloSoporte} (minuta de tercero, SOPORTE_INGRESOS) no entran.
 */
public final class OcrExpedienteTexto {

  private OcrExpedienteTexto() {}

  public record DocOcr(String id, String tipo, String nombre, String texto) {}

  public static String paraClaude(OcrSessionCacheService cache, List<String> sessionIds) {
    if (cache == null || sessionIds == null) {
      return "";
    }
    for (String raw : sessionIds) {
      if (!StringUtils.hasText(raw)) {
        continue;
      }
      String id = raw.trim();
      String marcado = desdeResultados(cache.listResults(id));
      if (StringUtils.hasText(marcado)) {
        return marcado;
      }
      String envuelto = envolverPlano(cache.getConsolidated(id));
      if (StringUtils.hasText(envuelto)) {
        return envuelto;
      }
    }
    return "";
  }

  public static String desdeResultados(List<OcrFileResult> results) {
    if (results == null || results.isEmpty()) {
      return "";
    }
    List<DocOcr> docs =
        results.stream()
            .filter(r -> r != null && r.legible() && StringUtils.hasText(r.textoExtraido()))
            .filter(r -> !LegalDocument.esSoloSoporte(r.tipoDocumento()))
            .map(
                r ->
                    new DocOcr(
                        r.fileId(), r.tipoDocumento(), r.fileName(), r.textoExtraido()))
            .toList();
    return documentos(docs);
  }

  public static String documentos(List<DocOcr> docs) {
    if (docs == null || docs.isEmpty()) {
      return "";
    }
    StringBuilder sb = new StringBuilder();
    sb.append("<expediente_ocr>\n");
    int n = 0;
    for (DocOcr doc : docs) {
      if (doc == null || !StringUtils.hasText(doc.texto())) {
        continue;
      }
      // EJ-4 / EJ-2: no mandar soportes de notaría al análisis IA (también vía loadOcrMarcado).
      if (LegalDocument.esSoloSoporte(doc.tipo())) {
        continue;
      }
      n++;
      String id = StringUtils.hasText(doc.id()) ? doc.id().trim() : "doc-" + n;
      sb.append("<documento id=\"").append(xml(id)).append("\"");
      if (StringUtils.hasText(doc.tipo())) {
        sb.append(" tipo=\"").append(xml(doc.tipo().trim())).append("\"");
      }
      if (StringUtils.hasText(doc.nombre())) {
        sb.append(" nombre=\"").append(xml(doc.nombre().trim())).append("\"");
      }
      sb.append(">\n");
      sb.append(RecorteEscritura.aplicarA(doc.tipo(), doc.texto().trim()));
      sb.append("\n</documento>\n");
    }
    if (n == 0) {
      return "";
    }
    sb.append("</expediente_ocr>");
    return sb.toString();
  }

  public static String envolverPlano(String texto) {
    if (!StringUtils.hasText(texto)) {
      return "";
    }
    String body = texto.trim();
    if (body.contains("<documento")) {
      return body.contains("<expediente_ocr>")
          ? body
          : "<expediente_ocr>\n" + body + "\n</expediente_ocr>";
    }
    return "<expediente_ocr>\n<documento id=\"consolidado\">\n"
        + body
        + "\n</documento>\n</expediente_ocr>";
  }

  /** Cabeceras {@code <documento id tipo nombre>} del texto marcado, en orden (sin texto). */
  public static List<DocOcr> cabeceras(String marcado) {
    List<DocOcr> out = new ArrayList<>();
    if (!StringUtils.hasText(marcado)) {
      return out;
    }
    Matcher m = CABECERA.matcher(marcado);
    while (m.find()) {
      String attrs = m.group(1);
      out.add(
          new DocOcr(atributo(attrs, "id"), atributo(attrs, "tipo"), atributo(attrs, "nombre"), null));
    }
    return out;
  }

  /** Prefijo del tipo que recibe la IA para un documento OTRO: {@code OTRO: <descripción>}. */
  public static final String PREFIJO_OTRO = LegalDocument.TIPO_OTRO + ": ";

  /**
   * Los documentos OTRO van a la IA con su descripción como tipo ({@code tipo="OTRO: …"}). Se
   * reescriben solo las cabeceras cuyo id está en {@code descripcionPorId}; el texto no se toca.
   */
  public static String conDescripcionesOtro(String marcado, java.util.Map<String, String> descripcionPorId) {
    if (!StringUtils.hasText(marcado) || descripcionPorId == null || descripcionPorId.isEmpty()) {
      return marcado;
    }
    Matcher m = CABECERA.matcher(marcado);
    StringBuilder sb = new StringBuilder();
    while (m.find()) {
      String attrs = m.group(1);
      String id = atributo(attrs, "id");
      String descripcion = id == null ? null : descripcionPorId.get(id);
      String cabecera = m.group();
      if (StringUtils.hasText(descripcion)) {
        StringBuilder nueva = new StringBuilder("<documento id=\"").append(xml(id)).append("\"");
        nueva.append(" tipo=\"").append(xml(PREFIJO_OTRO + descripcion.trim())).append("\"");
        String nombre = atributo(attrs, "nombre");
        if (StringUtils.hasText(nombre)) {
          nueva.append(" nombre=\"").append(xml(nombre)).append("\"");
        }
        cabecera = nueva.append(">").toString();
      }
      m.appendReplacement(sb, Matcher.quoteReplacement(cabecera));
    }
    m.appendTail(sb);
    return sb.toString();
  }

  private static final Pattern CABECERA = Pattern.compile("<documento\\b([^>]*)>");

  private static String atributo(String attrs, String nombre) {
    Matcher m = Pattern.compile("\\b" + nombre + "=\"([^\"]*)\"").matcher(attrs);
    return m.find() ? unxml(m.group(1)) : null;
  }

  static String xml(String value) {
    return value
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("<", "&lt;")
        .replace(">", "&gt;");
  }

  private static String unxml(String value) {
    return value
        .replace("&quot;", "\"")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&amp;", "&");
  }
}
