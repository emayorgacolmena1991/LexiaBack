package com.lexia.api.modules.ia.ocr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

class NativeTextExtractorTest {

  @Test
  void legibleExigeDoscientosCaracteresNoBlancos() {
    assertFalse(NativeTextExtractor.legible(null));
    assertFalse(NativeTextExtractor.legible("a".repeat(199)));
    assertTrue(NativeTextExtractor.legible("a".repeat(200)));
  }

  @Test
  void legibleExigeSesentaPorcientoAlfanumerico() {
    assertFalse(NativeTextExtractor.legible("#".repeat(100) + "a".repeat(100)));
    assertTrue(NativeTextExtractor.legible("a".repeat(120) + "#".repeat(80)));
  }

  @Test
  void legibleRechazaReemplazoUnicode() {
    assertFalse(NativeTextExtractor.legible("a".repeat(250) + "�"));
  }

  @Test
  void extraerMarcaSoloLaPaginaConTextoReal() throws IOException {
    byte[] pdf = pdfDeDosPaginas();

    List<NativeTextExtractor.Pagina> paginas = NativeTextExtractor.extraer(pdf);

    assertEquals(2, paginas.size());
    assertTrue(paginas.get(0).legible(), "la página 1 tiene texto suficiente");
    assertFalse(paginas.get(1).legible(), "la página 2 está en blanco");
  }

  private static byte[] pdfDeDosPaginas() throws IOException {
    try (PDDocument doc = new PDDocument();
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      PDPage con = new PDPage();
      doc.addPage(con);
      doc.addPage(new PDPage());
      try (PDPageContentStream cs = new PDPageContentStream(doc, con)) {
        cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
        cs.beginText();
        cs.newLineAtOffset(40, 760);
        for (int i = 0; i < 12; i++) {
          cs.showText("Linea de prueba numero " + i + " para el cotejo nativo ABCDEFGHIJ");
          cs.newLineAtOffset(0, -14);
        }
        cs.endText();
      }
      doc.save(out);
      return out.toByteArray();
    }
  }
}
