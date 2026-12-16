package com.lexia.api.modules.expedientes.ejd;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.expedientes.caso.LegalCase;
import com.lexia.api.modules.expedientes.documentos.DocumentVersion;
import com.lexia.api.modules.expedientes.documentos.DocumentVersionRepository;
import com.lexia.api.modules.expedientes.documentos.ExtractedDataRepository;
import com.lexia.api.modules.expedientes.documentos.LegalDocument;
import com.lexia.api.modules.expedientes.documentos.LegalDocumentRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Carga por caso (no por documento): una consulta de versiones para todos los documentos y la
 * versión de mayor versionNo gana. Los resultados de V1–V6 dependen de estos datos, no del orden
 * de las consultas.
 */
class EjdDatosEvaluacionTest {

  private static final UUID TENANT = UUID.fromString("b1000000-0000-7000-8000-000000000001");
  private static final UUID CASO = UUID.fromString("c1000000-0000-7000-8000-000000000001");

  @Test
  void unaConsultaDeVersionesYGanaLaDeMayorNumero() {
    LegalDocumentRepository documents = mock(LegalDocumentRepository.class);
    DocumentVersionRepository documentVersions = mock(DocumentVersionRepository.class);
    ExtractedDataRepository extractedData = mock(ExtractedDataRepository.class);
    EjdValidationEvaluationService service = servicio(documents, documentVersions, extractedData);

    UUID doc1 = UUID.randomUUID();
    UUID doc2 = UUID.randomUUID();
    UUID doc3 = UUID.randomUUID();
    LegalDocument documento1 = documento(doc1);
    LegalDocument documento2 = documento(doc2);
    LegalDocument documento3 = documento(doc3);
    DocumentVersion version1Nueva = version(doc1, 2);
    DocumentVersion version1Vieja = version(doc1, 1);
    DocumentVersion version2 = version(doc2, 1);
    when(documents.findByCaseIdAndTenantIdAndDeletedAtIsNullOrderByUpdatedAtDesc(CASO, TENANT))
        .thenReturn(List.of(documento1, documento2, documento3));
    // Orden versionNo DESC: la primera de cada documento es la última.
    when(documentVersions.findByDocumentIdInAndTenantIdOrderByVersionNoDesc(anyCollection(), any()))
        .thenReturn(List.of(version1Nueva, version1Vieja, version2));

    EjdValidationEvaluationService.DatosEvaluacion datos = service.cargarDatos(legalCase());

    verify(documentVersions, times(1))
        .findByDocumentIdInAndTenantIdOrderByVersionNoDesc(anyCollection(), any());
    verify(documentVersions, never()).findFirstByDocumentIdAndTenantIdOrderByVersionNoDesc(any(), any());
    assertEquals(2, datos.ultimaVersion().get(doc1).getVersionNo());
    assertEquals(1, datos.ultimaVersion().get(doc2).getVersionNo());
    assertFalse(datos.ultimaVersion().containsKey(doc3));
    assertEquals(3, datos.documentos().size());
  }

  @Test
  void sinDocumentosNoConsultaVersiones() {
    LegalDocumentRepository documents = mock(LegalDocumentRepository.class);
    DocumentVersionRepository documentVersions = mock(DocumentVersionRepository.class);
    ExtractedDataRepository extractedData = mock(ExtractedDataRepository.class);
    EjdValidationEvaluationService service = servicio(documents, documentVersions, extractedData);

    EjdValidationEvaluationService.DatosEvaluacion datos = service.cargarDatos(legalCase());

    verify(documentVersions, never()).findByDocumentIdInAndTenantIdOrderByVersionNoDesc(any(), any());
    assertTrue(datos.ultimaVersion().isEmpty());
    assertTrue(datos.documentos().isEmpty());
  }

  @Test
  void elValorDerivadoSeCalculaUnaVezPorRequest() {
    LegalDocumentRepository documents = mock(LegalDocumentRepository.class);
    DocumentVersionRepository documentVersions = mock(DocumentVersionRepository.class);
    ExtractedDataRepository extractedData = mock(ExtractedDataRepository.class);
    EjdValidationEvaluationService service = servicio(documents, documentVersions, extractedData);
    int[] llamadas = {0};

    EjdValidationEvaluationService.DatosEvaluacion datos = service.cargarDatos(legalCase());
    datos.derivado("clave", () -> ++llamadas[0]);
    datos.derivado("clave", () -> ++llamadas[0]);

    assertEquals(1, llamadas[0]);
  }

  private static EjdValidationEvaluationService servicio(
      LegalDocumentRepository documents,
      DocumentVersionRepository documentVersions,
      ExtractedDataRepository extractedData) {
    return new EjdValidationEvaluationService(
        null, null, null, null, null, null, documents, documentVersions, extractedData,
        null, null, null, null, null, null);
  }

  private static LegalCase legalCase() {
    LegalCase legalCase = mock(LegalCase.class);
    when(legalCase.getTenantId()).thenReturn(TENANT);
    when(legalCase.getId()).thenReturn(CASO);
    return legalCase;
  }

  private static LegalDocument documento(UUID id) {
    LegalDocument documento = mock(LegalDocument.class);
    when(documento.getId()).thenReturn(id);
    return documento;
  }

  private static DocumentVersion version(UUID documentoId, int versionNo) {
    DocumentVersion version = mock(DocumentVersion.class);
    when(version.getDocumentId()).thenReturn(documentoId);
    when(version.getVersionNo()).thenReturn(versionNo);
    return version;
  }
}
