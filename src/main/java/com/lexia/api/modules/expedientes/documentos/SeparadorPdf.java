package com.lexia.api.modules.expedientes.documentos;

import com.lexia.api.common.api.ApiException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;

/** Parte un PDF por rangos de páginas (1-based, extremos incluidos), sin tocar el original. */
public final class SeparadorPdf {

  /** Una parte pedida por el usuario: páginas {@code desde..hasta} y su tipo documental. */
  public record Parte(int desde, int hasta, String codigoTipo) {}

  private SeparadorPdf() {}

  public static int paginas(byte[] pdf) {
    try (PDDocument doc = Loader.loadPDF(new RandomAccessReadBuffer(pdf))) {
      return doc.getNumberOfPages();
    } catch (IOException ex) {
      throw ApiException.badRequest("El archivo no es un PDF legible.");
    }
  }

  /**
   * Devuelve un PDF por parte, en el orden pedido. Valida rangos dentro de las páginas, sin
   * solapes y con tipo. Lanza {@link ApiException} si algo no cuadra.
   */
  public static List<byte[]> separar(byte[] pdf, List<Parte> partes) {
    if (partes == null || partes.isEmpty()) {
      throw ApiException.badRequest("Indica al menos una parte.");
    }
    try (PDDocument origen = Loader.loadPDF(new RandomAccessReadBuffer(pdf))) {
      int total = origen.getNumberOfPages();
      validar(partes, total);
      List<byte[]> salida = new ArrayList<>();
      for (Parte parte : partes) {
        try (PDDocument destino = new PDDocument()) {
          for (int p = parte.desde(); p <= parte.hasta(); p++) {
            destino.importPage(origen.getPage(p - 1));
          }
          ByteArrayOutputStream out = new ByteArrayOutputStream();
          destino.save(out);
          salida.add(out.toByteArray());
        }
      }
      return salida;
    } catch (IOException ex) {
      throw ApiException.badRequest("No se pudo separar el PDF: " + ex.getMessage());
    }
  }

  static void validar(List<Parte> partes, int totalPaginas) {
    boolean[] usada = new boolean[totalPaginas + 1];
    for (Parte parte : partes) {
      if (parte == null) {
        throw ApiException.badRequest("Parte vacía.");
      }
      if (parte.codigoTipo() == null || parte.codigoTipo().isBlank()) {
        throw ApiException.badRequest("Cada parte necesita un tipo de documento.");
      }
      if (parte.desde() < 1 || parte.hasta() > totalPaginas || parte.desde() > parte.hasta()) {
        throw ApiException.badRequest(
            "Rango de páginas inválido: " + parte.desde() + "–" + parte.hasta()
                + " (el PDF tiene " + totalPaginas + ").");
      }
      for (int p = parte.desde(); p <= parte.hasta(); p++) {
        if (usada[p]) {
          throw ApiException.badRequest("La página " + p + " está en más de una parte.");
        }
        usada[p] = true;
      }
    }
  }
}
