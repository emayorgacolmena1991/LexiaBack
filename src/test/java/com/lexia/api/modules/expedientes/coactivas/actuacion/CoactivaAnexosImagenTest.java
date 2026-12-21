package com.lexia.api.modules.expedientes.coactivas.actuacion;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import com.lexia.api.modules.expedientes.minutas.DocxMinutaRenderer;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;

class CoactivaAnexosImagenTest {

  private static byte[] png(int ancho, int alto) throws Exception {
    BufferedImage img = new BufferedImage(ancho, alto, BufferedImage.TYPE_INT_RGB);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ImageIO.write(img, "png", out);
    return out.toByteArray();
  }

  private static byte[] docxConMarcador(String marcador) throws Exception {
    try (XWPFDocument doc = new XWPFDocument();
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      doc.createParagraph().createRun().setText("Antes del anexo");
      doc.createParagraph().createRun().setText(marcador);
      doc.createParagraph().createRun().setText("Después del anexo");
      doc.write(out);
      return out.toByteArray();
    }
  }

  private static int imagenes(byte[] docx) throws Exception {
    try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
      return doc.getAllPictures().size();
    }
  }

  private static boolean contiene(byte[] docx, String texto) throws Exception {
    try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx))) {
      return doc.getParagraphs().stream().map(XWPFParagraph::getText).anyMatch(t -> t.contains(texto));
    }
  }

  @Test
  void insertaCadaImagenEnElLugarDelMarcador() throws Exception {
    byte[] docx = docxConMarcador(CoactivaAnexosImagen.MARCADOR);

    byte[] salida = CoactivaAnexosImagen.insertar(docx, List.of(png(40, 20), png(20, 40)));

    try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(salida))) {
      assertEquals(2, doc.getAllPictures().size());
    }
    assertFalse(contiene(salida, CoactivaAnexosImagen.MARCADOR));
    assertTrue(contiene(salida, "Antes del anexo"));
    assertTrue(contiene(salida, "Después del anexo"));
  }

  @Test
  void sinImagenesDevuelveElDocumentoTalCual() throws Exception {
    byte[] docx = docxConMarcador(CoactivaAnexosImagen.MARCADOR);

    assertArrayEquals(docx, CoactivaAnexosImagen.insertar(docx, List.of()));
  }

  @Test
  void sinMarcadorDevuelveElDocumentoTalCual() throws Exception {
    byte[] docx = docxConMarcador("OTRO TEXTO");

    assertArrayEquals(docx, CoactivaAnexosImagen.insertar(docx, List.of(png(10, 10))));
  }

  @Test
  void tipoImagenReconoceJpgYPngPorFirma() throws Exception {
    assertEquals(Document.PICTURE_TYPE_PNG, CoactivaAnexosImagen.tipoImagen(png(4, 4)));
    assertEquals(
        Document.PICTURE_TYPE_JPEG,
        CoactivaAnexosImagen.tipoImagen(new byte[] {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}));
    assertNull(CoactivaAnexosImagen.tipoImagen("%PDF-1.7".getBytes()));
    assertNull(CoactivaAnexosImagen.tipoImagen(null));
  }

  /** Plantilla real del informe de abono: el campo de anexo se renderiza y luego recibe las imágenes. */
  @Test
  void informeDeAbonoRealRecibeLosComprobantes() throws Exception {
    DocxMinutaRenderer renderer = new DocxMinutaRenderer();
    String ruta = "templates/coactivas/INFORME_HONORARIOS_ABONO_VARIABLES.docx";
    Map<String, Object> datos = new LinkedHashMap<>();
    for (String tag : renderer.tags(ruta)) {
      datos.put(tag, "x");
    }
    datos.put("anexo_1", CoactivaAnexosImagen.MARCADOR);

    byte[] docx = renderer.renderPlantilla(ruta, datos);
    byte[] salida = CoactivaAnexosImagen.insertar(docx, List.of(png(60, 40), png(40, 60)));

    // La plantilla ya trae sus propias imágenes (logos): se cuentan solo las nuevas.
    assertEquals(imagenes(docx) + 2, imagenes(salida));
    assertFalse(contiene(salida, CoactivaAnexosImagen.MARCADOR));
  }

  @Test
  void informeDeAbonoRealSinComprobantesDiceNoAdjunto() throws Exception {
    DocxMinutaRenderer renderer = new DocxMinutaRenderer();
    String ruta = "templates/coactivas/INFORME_HONORARIOS_ABONO_VARIABLES.docx";
    Map<String, Object> datos = new LinkedHashMap<>();
    for (String tag : renderer.tags(ruta)) {
      datos.put(tag, "x");
    }
    datos.put("anexo_1", "Comprobante no adjunto");

    byte[] docx = renderer.renderPlantilla(ruta, datos);

    assertTrue(contiene(docx, "Comprobante no adjunto"));
  }
}
