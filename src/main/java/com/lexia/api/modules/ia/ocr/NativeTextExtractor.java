package com.lexia.api.modules.ia.ocr;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

/**
 * Texto nativo de un PDF digital, página por página (PDFBox). Una página solo es legible si trae
 * suficiente texto real; el resto debe ir a Azure. No se conecta todavía al flujo de OCR.
 */
public final class NativeTextExtractor {

  static final int MIN_CARACTERES = 200;
  static final double MIN_ALFANUMERICO = 0.60;

  private NativeTextExtractor() {}

  public record Pagina(int numero, String texto, boolean legible) {}

  /** ≥ 200 caracteres no blancos, ≥ 60 % alfanuméricos y sin U+FFFD (texto corrupto). */
  public static boolean legible(String texto) {
    if (texto == null || texto.indexOf('�') >= 0) {
      return false;
    }
    int noBlancos = 0;
    int alfanumericos = 0;
    for (int i = 0; i < texto.length(); i++) {
      char c = texto.charAt(i);
      if (Character.isWhitespace(c)) {
        continue;
      }
      noBlancos++;
      if (Character.isLetterOrDigit(c)) {
        alfanumericos++;
      }
    }
    return noBlancos >= MIN_CARACTERES && alfanumericos >= MIN_ALFANUMERICO * noBlancos;
  }

  public static List<Pagina> extraer(byte[] pdf) throws IOException {
    try (PDDocument doc = Loader.loadPDF(pdf)) {
      int total = doc.getNumberOfPages();
      List<Pagina> out = new ArrayList<>(total);
      for (int n = 1; n <= total; n++) {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setStartPage(n);
        stripper.setEndPage(n);
        String texto = stripper.getText(doc);
        out.add(new Pagina(n, texto, legible(texto)));
      }
      return out;
    }
  }
}
