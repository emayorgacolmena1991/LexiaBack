package com.lexia.api.modules.expedientes.minutas;

import com.lexia.api.common.api.ApiException;
import fr.opensagres.poi.xwpf.converter.pdf.PdfConverter;
import fr.opensagres.poi.xwpf.converter.pdf.PdfOptions;
import jakarta.annotation.PostConstruct;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Pipeline de previsualización .docx → .pdf (TICKET-INT-102 [B]).
 *
 * <p>Si {@code lexia.minutas.soffice-path} apunta a un ejecutable de LibreOffice se usa en modo
 * headless (máxima fidelidad de estilos, tablas y márgenes), con perfil temporal, tope de tiempo y
 * tope de conversiones simultáneas. En caso contrario, o si LibreOffice falla, se convierte en Java
 * puro con xdocreport (Apache POI + iText) y la respuesta lo indica con {@link Conversor#RESPALDO}.
 * El .docx descargable nunca pasa por este conversor.
 */
@Service
public class DocxPdfConverter {

  private static final Logger LOG = LoggerFactory.getLogger(DocxPdfConverter.class);
  private static final long TIMEOUT_SEG_POR_DEFECTO = 90;
  private static final int CONCURRENCIA_POR_DEFECTO = 2;

  /** Motor que produjo el PDF; la vista previa lo envía en la cabecera {@code X-Conversor}. */
  public enum Conversor {
    LIBREOFFICE,
    RESPALDO
  }

  public record Resultado(byte[] pdf, Conversor conversor) {}

  /** Arranca el proceso; inyectable para probar el flujo sin LibreOffice instalado. */
  @FunctionalInterface
  interface Lanzador {
    Process iniciar(List<String> comando) throws IOException;
  }

  private final String sofficePath;
  private final long timeoutSeg;
  private final Semaphore turnos;
  private final Lanzador lanzador;

  @Autowired
  public DocxPdfConverter(
      @Value("${lexia.minutas.soffice-path:}") String sofficePath,
      @Value("${lexia.minutas.soffice-timeout:90}") long timeoutSeg,
      @Value("${lexia.minutas.soffice-max-concurrent:2}") int maxConcurrent) {
    this(sofficePath, timeoutSeg, maxConcurrent, DocxPdfConverter::lanzarSoffice);
  }

  /** Solo xdocreport (ruta vacía) o LibreOffice con valores por defecto. */
  public DocxPdfConverter(String sofficePath) {
    this(
        sofficePath,
        TIMEOUT_SEG_POR_DEFECTO,
        CONCURRENCIA_POR_DEFECTO,
        DocxPdfConverter::lanzarSoffice);
  }

  DocxPdfConverter(String sofficePath, long timeoutSeg, int maxConcurrent, Lanzador lanzador) {
    this.sofficePath = sofficePath == null ? "" : sofficePath.trim();
    this.timeoutSeg = Math.max(1, timeoutSeg);
    this.turnos = new Semaphore(Math.max(1, maxConcurrent), true);
    this.lanzador = lanzador;
  }

  /** Un aviso al arrancar: sin ruta, o con una ruta que no existe. */
  @PostConstruct
  void avisarConfiguracion() {
    if (!StringUtils.hasText(sofficePath)) {
      LOG.warn(
          "LEXIA_SOFFICE_PATH sin configurar: las vistas previas usan el conversor de respaldo"
              + " (xdocreport)");
    } else if (!new File(sofficePath).isFile()) {
      LOG.warn(
          "LEXIA_SOFFICE_PATH apunta a un ejecutable que no existe ({}): las vistas previas usan"
              + " el conversor de respaldo",
          sofficePath);
    }
  }

  public byte[] toPdf(byte[] docx) {
    return convertir(docx).pdf();
  }

  public Resultado convertir(byte[] docx) {
    if (docx == null || docx.length == 0) {
      throw ApiException.badRequest("No hay documento .docx para previsualizar.");
    }
    if (StringUtils.hasText(sofficePath)) {
      try {
        return new Resultado(conLibreOffice(docx), Conversor.LIBREOFFICE);
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
        LOG.warn("Conversión con LibreOffice interrumpida; se usa el conversor de respaldo");
      } catch (Exception e) {
        LOG.warn(
            "LibreOffice no convirtió la vista previa ({}); se usa el conversor de respaldo",
            motivo(e));
      }
    }
    return new Resultado(conXdocreport(docx), Conversor.RESPALDO);
  }

  byte[] conXdocreport(byte[] docx) {
    try (XWPFDocument doc = new XWPFDocument(new ByteArrayInputStream(docx));
        ByteArrayOutputStream out = new ByteArrayOutputStream()) {
      PdfConverter.getInstance().convert(doc, out, PdfOptions.create());
      byte[] pdf = out.toByteArray();
      LOG.info("Minuta convertida a PDF (xdocreport) bytes={}", pdf.length);
      return pdf;
    } catch (Exception e) {
      String detail = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
      LOG.error("Error convirtiendo minuta a PDF: {}", detail, e);
      throw ApiException.badRequest("No se pudo generar la vista previa en PDF: " + detail);
    }
  }

  private byte[] conLibreOffice(byte[] docx) throws IOException, InterruptedException {
    if (!new File(sofficePath).isFile()) {
      throw new IOException("ejecutable no encontrado");
    }
    if (!turnos.tryAcquire(timeoutSeg, TimeUnit.SECONDS)) {
      throw new IOException("sin turno libre de LibreOffice en " + timeoutSeg + " s");
    }
    // Temporal del sistema: nada de la conversión queda bajo las carpetas de almacenamiento.
    Path dir = null;
    try {
      dir = Files.createTempDirectory("lexia-pv-");
      Path in = dir.resolve("minuta.docx");
      Path outPdf = dir.resolve("minuta.pdf");
      Files.write(in, docx);
      // Perfil propio por conversión: sin bloqueos ni estado compartido entre procesos.
      String perfil = dir.resolve("perfil").toUri().toString();
      Process p =
          lanzador.iniciar(
              List.of(
                  sofficePath,
                  "-env:UserInstallation=" + perfil,
                  "--headless",
                  "--norestore",
                  "--convert-to",
                  "pdf",
                  "--outdir",
                  dir.toString(),
                  in.toString()));
      try {
        if (!p.waitFor(timeoutSeg, TimeUnit.SECONDS)) {
          throw new IOException("timeout de LibreOffice (" + timeoutSeg + " s)");
        }
        if (p.exitValue() != 0 || !Files.isRegularFile(outPdf)) {
          throw new IOException("LibreOffice exit=" + p.exitValue());
        }
        byte[] pdf = Files.readAllBytes(outPdf);
        LOG.info("Minuta convertida a PDF (LibreOffice) bytes={}", pdf.length);
        return pdf;
      } finally {
        terminarSiViva(p);
      }
    } finally {
      if (dir != null) {
        borrarDirectorio(dir);
      }
      turnos.release();
    }
  }

  private static Process lanzarSoffice(List<String> comando) throws IOException {
    // La salida se descarta: LibreOffice no debe llenar un buffer que nadie lee.
    return new ProcessBuilder(comando)
        .redirectErrorStream(true)
        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
        .start();
  }

  /** Mata el proceso y sus hijos (soffice.exe arranca soffice.bin) si siguen vivos. */
  private static void terminarSiViva(Process p) throws InterruptedException {
    if (!p.isAlive()) {
      return;
    }
    p.descendants().forEach(ProcessHandle::destroyForcibly);
    p.destroyForcibly();
    p.waitFor(5, TimeUnit.SECONDS);
  }

  /** Solo el tipo de error; nunca contenido del documento. */
  private static String motivo(Exception e) {
    return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
  }

  /** LibreOffice puede dejar otros archivos (bloqueos, perfiles): se borra todo el directorio. */
  static void borrarDirectorio(Path dir) {
    try (Stream<Path> rutas = Files.walk(dir)) {
      rutas
          .sorted(Comparator.reverseOrder())
          .forEach(
              ruta -> {
                try {
                  Files.deleteIfExists(ruta);
                } catch (IOException ex) {
                  LOG.warn("No se pudo borrar el temporal {}: {}", ruta, ex.getMessage());
                }
              });
    } catch (IOException ex) {
      LOG.warn("No se pudo recorrer el temporal {}: {}", dir, ex.getMessage());
    }
  }
}
