package com.lexia.api.modules.ia.ocr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore.DocumentoExtraidoDTO;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Caso 8: el caso tiene 1 documento y su borrador de origen 8; el cotejo suma sin repetir. */
class OcrCotejoCasoOrigenTest {

  @Test
  void casoConUnDocumentoYBorradorConOchoSumaSinRepetirElMismoTexto() {
    List<DocumentoExtraidoDTO> delCaso =
        List.of(dto("472ed724", "PODER"));
    List<DocumentoExtraidoDTO> delBorrador =
        List.of(
            dto("DOC-992FA54A", "PODER"),
            dto("DOC-23874E2D", "AVALUO"),
            dto("DOC-CA4E103F", "LIQUIDACION_HIPOTECA_ANT"),
            dto("DOC-0CE5BFCA", "PODER"),
            dto("DOC-BFB3DC57", "PODER"),
            dto("DOC-F9F6DA12", "RUC"),
            dto("DOC-F89FF993", "CEDULA"),
            dto("DOC-94A51359", "CEDULA"));
    Map<String, String> textos =
        Map.of(
            "472ed724", "TEXTO PODER",
            "DOC-992FA54A", "TEXTO PODER",
            "DOC-23874E2D", "TEXTO AVALUO",
            "DOC-CA4E103F", "TEXTO LIQUIDACION",
            "DOC-0CE5BFCA", "TEXTO PODER 2",
            "DOC-BFB3DC57", "TEXTO PODER 3",
            "DOC-F9F6DA12", "TEXTO RUC",
            "DOC-F89FF993", "TEXTO CEDULA 1",
            "DOC-94A51359", "TEXTO CEDULA 2");

    List<DocumentoExtraidoDTO> sumados = OcrCotejoService.sumarSinRepetir(delCaso, delBorrador, textos);

    assertEquals(8, sumados.size());
    assertEquals(1, sumados.stream().filter(d -> d.documentoId().equals("472ed724")).count());
    assertFalse(sumados.stream().anyMatch(d -> d.documentoId().equals("DOC-992FA54A")));
  }

  private static DocumentoExtraidoDTO dto(String id, String tipo) {
    return new DocumentoExtraidoDTO(id, tipo, id + ".pdf", "resumen", Map.of());
  }
}
