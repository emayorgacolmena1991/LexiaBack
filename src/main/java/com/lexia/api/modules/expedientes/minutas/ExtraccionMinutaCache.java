package com.lexia.api.modules.expedientes.minutas;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.modules.expedientes.documentos.ExtractedData;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Extracción IA de la minuta guardada en {@code extracted_data} (grupo {@value #GRUPO}), una por
 * producto y tipo de plantilla. Se borra junto con el análisis del expediente (ver
 * IaAnalysisService), así que una re-extracción siempre parte de documentos nuevos.
 */
@Component
public class ExtraccionMinutaCache {

  public static final String GRUPO = "minuta_ia";

  private static final Logger LOG = LoggerFactory.getLogger(ExtraccionMinutaCache.class);

  private final ExtractedDataRepository extractedData;
  private final ObjectMapper objectMapper;

  public ExtraccionMinutaCache(ExtractedDataRepository extractedData, ObjectMapper objectMapper) {
    this.extractedData = extractedData;
    this.objectMapper = objectMapper;
  }

  public Optional<MinutaViviendaData> leer(
      UUID tenantId, UUID caseId, String productCode, String templateKind) {
    String etiqueta = etiqueta(productCode, templateKind);
    return extractedData
        .findByCaseIdAndTenantIdAndFieldGroupOrderByFieldLabelAsc(caseId, tenantId, GRUPO)
        .stream()
        .filter(row -> etiqueta.equals(row.getFieldLabel()) && row.getFieldValue() != null)
        .findFirst()
        .flatMap(row -> deserializar(caseId, row.getFieldValue()));
  }

  /** Si no se puede serializar, la minuta sigue con su extracción; solo se pierde la caché. */
  public void guardar(
      UUID tenantId, UUID caseId, String productCode, String templateKind, MinutaViviendaData data) {
    try {
      String json = objectMapper.writeValueAsString(data);
      String etiqueta = etiqueta(productCode, templateKind);
      extractedData
          .findByCaseIdAndTenantIdAndFieldGroupOrderByFieldLabelAsc(caseId, tenantId, GRUPO)
          .stream()
          .filter(row -> etiqueta.equals(row.getFieldLabel()))
          .forEach(extractedData::delete);
      extractedData.save(
          ExtractedData.create(
              tenantId, caseId, etiqueta(productCode, templateKind), json, GRUPO));
    } catch (JsonProcessingException e) {
      LOG.warn("Minuta case={}: no se pudo guardar la extracción en caché", caseId, e);
    }
  }

  private Optional<MinutaViviendaData> deserializar(UUID caseId, String json) {
    try {
      return Optional.of(objectMapper.readValue(json, MinutaViviendaData.class));
    } catch (JsonProcessingException e) {
      LOG.warn("Minuta case={}: extracción en caché ilegible; se vuelve a extraer", caseId, e);
      return Optional.empty();
    }
  }

  static String etiqueta(String productCode, String templateKind) {
    return "extraccion::"
        + (productCode == null ? "" : productCode.trim().toUpperCase(Locale.ROOT))
        + "::"
        + (templateKind == null ? "" : templateKind.trim().toUpperCase(Locale.ROOT));
  }
}
