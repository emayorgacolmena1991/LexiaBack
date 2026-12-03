package com.lexia.api.modules.expedientes.documentos;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.lexia.api.common.api.ApiException;
import java.io.ByteArrayOutputStream;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.Test;

class SeparadorPdfTest {

  private static byte[] pdfDePaginas(int n) throws Exception {
    try (PDDocument doc = new PDDocument()) {
      for (int i = 0; i < n; i++) {
        doc.addPage(new PDPage());
      }
      ByteArrayOutputStream out = new ByteArrayOutputStream();
      doc.save(out);
      return out.toByteArray();
    }
  }

  private static int paginasDe(byte[] pdf) throws Exception {
    try (PDDocument doc = Loader.loadPDF(new RandomAccessReadBuffer(pdf))) {
      return doc.getNumberOfPages();
    }
  }

  @Test
  void separaEnPartesConLasPaginasPedidas() throws Exception {
    byte[] origen = pdfDePaginas(4);
    List<byte[]> partes =
        SeparadorPdf.separar(
            origen,
            List.of(
                new SeparadorPdf.Parte(1, 2, "HISTORIA_DOMINIO"),
                new SeparadorPdf.Parte(3, 4, "AVALUO")));
    assertEquals(2, partes.size());
    assertEquals(2, paginasDe(partes.get(0)));
    assertEquals(2, paginasDe(partes.get(1)));
    assertEquals(4, SeparadorPdf.paginas(origen));
  }

  @Test
  void rechazaRangoFueraDelPdf() throws Exception {
    byte[] origen = pdfDePaginas(2);
    assertThrows(
        ApiException.class,
        () -> SeparadorPdf.separar(origen, List.of(new SeparadorPdf.Parte(1, 3, "CEDULA"))));
  }

  @Test
  void rechazaPaginaEnDosPartes() throws Exception {
    byte[] origen = pdfDePaginas(3);
    assertThrows(
        ApiException.class,
        () ->
            SeparadorPdf.separar(
                origen,
                List.of(
                    new SeparadorPdf.Parte(1, 2, "CEDULA"),
                    new SeparadorPdf.Parte(2, 3, "AVALUO"))));
  }

  @Test
  void exigeTipoEnCadaParte() throws Exception {
    byte[] origen = pdfDePaginas(1);
    assertThrows(
        ApiException.class,
        () -> SeparadorPdf.separar(origen, List.of(new SeparadorPdf.Parte(1, 1, " "))));
  }
}
