package com.lexia.api.modules.notary.municipal;

import com.lexia.api.modules.expedientes.documentos.ExtractedData;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class MunicipalCodigoCatastralResolver {

  private static final List<String> FIELD_HINTS =
      List.of(
          "inmueble.clavecatastral",
          "inmueble.codigocatastral",
          "codigo.catastral",
          "clavecatastral",
          "codigocatastral");

  private final ExtractedDataRepository extracted;

  public MunicipalCodigoCatastralResolver(ExtractedDataRepository extracted) {
    this.extracted = extracted;
  }

  public Optional<String> resolve(UUID firmTenantId, UUID firmLegalCaseId) {
    List<ExtractedData> rows =
        extracted.findByCaseIdAndTenantIdOrderByFieldLabelAsc(firmLegalCaseId, firmTenantId);
    for (ExtractedData row : rows) {
      String label = normalizeKey(row.getFieldLabel());
      if (label.isBlank()) {
        continue;
      }
      for (String hint : FIELD_HINTS) {
        if (label.contains(hint) || label.endsWith("catastral")) {
          String value = normalizeCatastral(row.getFieldValue());
          if (!value.isBlank()) {
            return Optional.of(value);
          }
        }
      }
    }
    return Optional.empty();
  }

  static String normalizeCatastral(String raw) {
    if (raw == null) {
      return "";
    }
    String trimmed = raw.trim();
    if (trimmed.isEmpty()) {
      return "";
    }
    return trimmed.replaceAll("\\s+", "");
  }

  private static String normalizeKey(String label) {
    if (label == null) {
      return "";
    }
    return label.toLowerCase(Locale.ROOT).replace("_", "").replace(" ", "").replace("-", "");
  }
}