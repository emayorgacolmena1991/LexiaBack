package com.lexia.api.modules.expedientes.coactivas.actuacion;

import com.lexia.api.common.api.ApiException;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.openxml4j.exceptions.InvalidFormatException;

/**
 * Inserta los comprobantes (imágenes) de los abonos en el lugar donde la plantilla tiene el campo
 * de anexo. El mapper pone {@link #MARCADOR} en ese campo cuando hay imágenes; aquí se reemplaza
 * el párrafo marcado por las imágenes, en orden. Así la plantilla no necesita tags de imagen.
 */
public final class CoactivaAnexosImagen {

  /** Texto que el mapper deja en el campo de anexo cuando hay comprobantes adjuntos. */
  public static final String MARCADOR = "ANEXOS_COMPROBANTES";

  /** Ancho de cada comprobante dentro del documento: 15 cm (EMU = 1/360000 cm). */
  private static final int ANCHO_EMU = 5_400_000;

  private CoactivaAnexosImagen() {}

  /** Tipo de imagen por firma del archivo, o {@code null} si no es JPG ni PNG. */
  public static Integer tipoImagen(byte[] bytes) {
    if (bytes == null || bytes.length < 4) {
      return null;
    }
    if ((bytes[0] & 0xFF) == 0x89 && bytes[1] == 'P' && bytes[2] == 'N' && bytes[3] == 'G') {
      return Document.PICTURE_TYPE_PNG;
    }
    if ((bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8 && (bytes[2] & 0xFF) == 0xFF) {
      return Document.PICTURE_TYPE_JPEG;
    }
    return null;
  }

  /**
   * Reemplaza el párrafo con {@link #MARCADOR} por las imágenes, una detrás de otra. Sin imágenes
   * o sin párrafo marcado, devuelve el documento tal cual.
   */
  public static byte[] insertar(byte[] docx, List<byte[]> imagenes) {
    if (imagenes == null || imagenes.isEmpty()) {
      return docx;
    }
    try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx));
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      XWPFParagraph marca = buscarMarcador(doc);
      if (marca == null) {
        return docx;
      }
      for (int i = marca.getRuns().size() - 1; i >= 0; i--) {
        marca.removeRun(i);
      }
      int n = 0;
      for (byte[] bytes : imagenes) {
        Integer tipo = tipoImagen(bytes);
        if (tipo == null) {
          throw ApiException.badRequest("Un comprobante adjunto no es JPG ni PNG.");
        }
        n++;
        XWPFRun run = marca.createRun();
        if (n > 1) {
          run.addBreak();
        }
        int alto = altoProporcional(bytes);
        run.addPicture(new ByteArrayInputStream(bytes), tipo, "comprobante-" + n, ANCHO_EMU, alto);
      }
      doc.write(out);
      return out.toByteArray();
    } catch (InvalidFormatException | IOException ex) {
      throw ApiException.badRequest("No se pudieron insertar los comprobantes: " + ex.getMessage());
    }
  }

  private static XWPFParagraph buscarMarcador(XWPFDocument doc) {
    for (XWPFParagraph p : doc.getParagraphs()) {
      if (MARCADOR.equals(p.getText().trim())) {
        return p;
      }
    }
    return null;
  }

  /** Alto en EMU manteniendo la proporción; si no se puede leer la imagen, cuadrado. */
  private static int altoProporcional(byte[] bytes) {
    try {
      BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
      if (img == null || img.getWidth() == 0) {
        return ANCHO_EMU;
      }
      return (int) ((long) ANCHO_EMU * img.getHeight() / img.getWidth());
    } catch (IOException ex) {
      return ANCHO_EMU;
    }
  }
}
