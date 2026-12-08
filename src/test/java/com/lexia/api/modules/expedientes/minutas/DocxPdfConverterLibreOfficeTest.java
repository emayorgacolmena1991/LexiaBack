package com.lexia.api.modules.expedientes.minutas;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;

/** Ruta de LibreOffice con procesos simulados: no necesita soffice instalado ni base de datos. */
class DocxPdfConverterLibreOfficeTest {

  private static final byte[] PDF = "%PDF-1.4 simulado".getBytes(StandardCharsets.US_ASCII);
  private static final byte[] DOCX_FALSO = {1, 2, 3};
  private static final String PLANTILLA =
      "templates/escrituracion/VIVIENDA HIPOTECADA BIESS/MINUTA_COMPRAVENTA_HIPOTECA.docx";

  @TempDir Path tmp;

  private Logger logger;
  private ListAppender<ILoggingEvent> logs;

  @BeforeEach
  void capturarLogs() {
    logger = (Logger) LoggerFactory.getLogger(DocxPdfConverter.class);
    logs = new ListAppender<>();
    logs.start();
    logger.addAppender(logs);
  }

  @AfterEach
  void soltarLogs() {
    logger.detachAppender(logs);
  }

  @Test
  void rutaVaciaUsaRespaldoSinLanzarLibreOffice() throws IOException {
    DocxPdfConverter conversor = new DocxPdfConverter("", 90, 2, noDebeLanzar());

    DocxPdfConverter.Resultado vista = conversor.convertir(docxReal());

    assertEquals(DocxPdfConverter.Conversor.RESPALDO, vista.conversor());
    assertTrue(new String(vista.pdf(), 0, 5, StandardCharsets.US_ASCII).startsWith("%PDF-"));
    assertFalse(hayWarn(), "sin ruta no hay WARN por conversión: el aviso es al arrancar");
  }

  @Test
  void rutaInexistenteUsaRespaldoYAvisa() throws IOException {
    String inexistente = tmp.resolve("no-existe").resolve("soffice.exe").toString();
    DocxPdfConverter conversor = new DocxPdfConverter(inexistente, 90, 2, noDebeLanzar());

    DocxPdfConverter.Resultado vista = conversor.convertir(docxReal());

    assertEquals(DocxPdfConverter.Conversor.RESPALDO, vista.conversor());
    assertTrue(hayWarn("ejecutable no encontrado"));
  }

  @Test
  void avisoAlArrancarSinRutaYConRutaInexistente() {
    new DocxPdfConverter("").avisarConfiguracion();
    assertTrue(hayWarn("LEXIA_SOFFICE_PATH sin configurar"));

    logs.list.clear();
    String inexistente = tmp.resolve("soffice.exe").toString();
    new DocxPdfConverter(inexistente).avisarConfiguracion();
    assertTrue(hayWarn(inexistente), "el WARN al arrancar muestra la ruta configurada");
  }

  @Test
  void conLibreOfficeDevuelvePdfConPerfilTemporal() throws IOException {
    List<List<String>> comandos = new ArrayList<>();
    DocxPdfConverter conversor = conversorFalso(comandos, 0, true, null);

    DocxPdfConverter.Resultado vista = conversor.convertir(DOCX_FALSO);

    assertEquals(DocxPdfConverter.Conversor.LIBREOFFICE, vista.conversor());
    assertArrayEquals(PDF, vista.pdf());
    List<String> comando = comandos.get(0);
    assertTrue(comando.stream().anyMatch(a -> a.startsWith("-env:UserInstallation=file:")));
    assertTrue(comando.contains("--headless"));
  }

  @Test
  void timeoutMataElProcesoYUsaRespaldo() throws IOException {
    AtomicReference<ProcesoSimulado> proceso = new AtomicReference<>();
    DocxPdfConverter conversor =
        new DocxPdfConverter(
            rutaEjecutableFalsa(),
            1,
            2,
            comando -> {
              ProcesoSimulado p = new ProcesoSimulado(true, 0, 0, null);
              proceso.set(p);
              return p;
            });

    DocxPdfConverter.Resultado vista = conversor.convertir(docxReal());

    assertEquals(DocxPdfConverter.Conversor.RESPALDO, vista.conversor());
    assertTrue(proceso.get().destruido.get(), "el proceso vencido debe quedar terminado");
    assertTrue(hayWarn("timeout de LibreOffice"));
  }

  @Test
  void temporalesSeBorranTambienEnError() throws IOException {
    List<List<String>> comandos = new ArrayList<>();
    DocxPdfConverter conversor = conversorFalso(comandos, 1, false, null);

    DocxPdfConverter.Resultado vista = conversor.convertir(docxReal());

    assertEquals(DocxPdfConverter.Conversor.RESPALDO, vista.conversor());
    assertTrue(hayWarn("LibreOffice exit=1"));
    List<String> comando = comandos.get(0);
    Path outdir = Path.of(comando.get(comando.indexOf("--outdir") + 1));
    assertFalse(Files.exists(outdir), "el directorio temporal debe borrarse aunque falle");
  }

  @Test
  void conversionesSimultaneasRespetanElLimite() throws Exception {
    ProcesoSimulado.Contador contador = new ProcesoSimulado.Contador();
    DocxPdfConverter conversor =
        new DocxPdfConverter(
            rutaEjecutableFalsa(),
            90,
            2,
            comando -> {
              escribirPdf(comando);
              return new ProcesoSimulado(false, 300, 0, contador);
            });

    ExecutorService pool = Executors.newFixedThreadPool(4);
    try {
      CountDownLatch salida = new CountDownLatch(1);
      List<Future<DocxPdfConverter.Resultado>> futuros = new ArrayList<>();
      for (int i = 0; i < 4; i++) {
        futuros.add(
            pool.submit(
                () -> {
                  salida.await();
                  return conversor.convertir(DOCX_FALSO);
                }));
      }
      salida.countDown();
      for (Future<DocxPdfConverter.Resultado> f : futuros) {
        DocxPdfConverter.Resultado vista = f.get(60, TimeUnit.SECONDS);
        assertEquals(DocxPdfConverter.Conversor.LIBREOFFICE, vista.conversor());
      }
    } finally {
      pool.shutdownNow();
    }
    assertTrue(contador.maximo() <= 2, "procesos simultáneos: " + contador.maximo());
    assertEquals(2, contador.maximo(), "con cuatro peticiones el límite de dos debe alcanzarse");
  }

  // ------------------------------------------------------------------ utilidades

  /** Lanzador que no debe ejecutarse: si se llama, el test falla. */
  private static DocxPdfConverter.Lanzador noDebeLanzar() {
    return comando -> {
      throw new AssertionError("no debe lanzar LibreOffice");
    };
  }

  /** Lanzador que registra el comando y termina con {@code exit}; opcionalmente deja un PDF. */
  private static DocxPdfConverter.Lanzador lanzadorFalso(
      List<List<String>> comandos, int exit, boolean dejaPdf, ProcesoSimulado.Contador contador) {
    return comando -> {
      comandos.add(comando);
      if (dejaPdf) {
        escribirPdf(comando);
      }
      return new ProcesoSimulado(false, 0, exit, contador);
    };
  }

  private DocxPdfConverter conversorFalso(
      List<List<String>> comandos, int exit, boolean dejaPdf, ProcesoSimulado.Contador contador) {
    return new DocxPdfConverter(
        rutaEjecutableFalsa(), 90, 2, lanzadorFalso(comandos, exit, dejaPdf, contador));
  }

  private static void escribirPdf(List<String> comando) throws IOException {
    Path outdir = Path.of(comando.get(comando.indexOf("--outdir") + 1));
    Files.write(outdir.resolve("minuta.pdf"), PDF);
  }

  /** El código comprueba que el ejecutable exista; el archivo vacío basta. */
  private String rutaEjecutableFalsa() {
    try {
      Path exe = tmp.resolve("soffice-falso.exe");
      if (!Files.exists(exe)) {
        Files.write(exe, new byte[] {0});
      }
      return exe.toString();
    } catch (IOException e) {
      throw new IllegalStateException(e);
    }
  }

  private static byte[] docxReal() throws IOException {
    try (InputStream in =
        DocxPdfConverterLibreOfficeTest.class.getClassLoader().getResourceAsStream(PLANTILLA)) {
      if (in == null) {
        fail("falta la plantilla de prueba: " + PLANTILLA);
      }
      return in.readAllBytes();
    }
  }

  private boolean hayWarn() {
    return logs.list.stream().anyMatch(e -> e.getLevel() == Level.WARN);
  }

  private boolean hayWarn(String fragmento) {
    return logs.list.stream()
        .filter(e -> e.getLevel() == Level.WARN)
        .anyMatch(e -> e.getFormattedMessage().contains(fragmento));
  }

  /**
   * Proceso simulado. Con {@code cuelga}, el tiempo vence y el proceso sigue vivo hasta
   * {@link #destroyForcibly()}. Si no cuelga, termina tras {@code duracionMs} con {@code exit}.
   */
  static final class ProcesoSimulado extends Process {

    /** Procesos activos y su máximo, para comprobar el límite de concurrencia. */
    static final class Contador {
      private final AtomicInteger activos = new AtomicInteger();
      private final AtomicInteger maximo = new AtomicInteger();

      int maximo() {
        return maximo.get();
      }
    }

    final AtomicBoolean vivo = new AtomicBoolean(true);
    final AtomicBoolean destruido = new AtomicBoolean(false);
    private final boolean cuelga;
    private final long duracionMs;
    private final int exit;
    private final Contador contador;

    ProcesoSimulado(boolean cuelga, long duracionMs, int exit, Contador contador) {
      this.cuelga = cuelga;
      this.duracionMs = duracionMs;
      this.exit = exit;
      this.contador = contador;
    }

    @Override
    public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
      if (cuelga && vivo.get()) {
        return false;
      }
      if (contador != null) {
        int ahora = contador.activos.incrementAndGet();
        contador.maximo.accumulateAndGet(ahora, Math::max);
      }
      try {
        Thread.sleep(duracionMs);
      } finally {
        if (contador != null) {
          contador.activos.decrementAndGet();
        }
        vivo.set(false);
      }
      return true;
    }

    @Override
    public int waitFor() throws InterruptedException {
      waitFor(0, TimeUnit.SECONDS);
      return exit;
    }

    @Override
    public int exitValue() {
      if (vivo.get()) {
        throw new IllegalThreadStateException("sigue vivo");
      }
      return exit;
    }

    @Override
    public void destroy() {
      destroyForcibly();
    }

    @Override
    public Process destroyForcibly() {
      destruido.set(true);
      vivo.set(false);
      return this;
    }

    @Override
    public boolean isAlive() {
      return vivo.get();
    }

    @Override
    public Stream<ProcessHandle> descendants() {
      return Stream.empty();
    }

    @Override
    public OutputStream getOutputStream() {
      return OutputStream.nullOutputStream();
    }

    @Override
    public InputStream getInputStream() {
      return InputStream.nullInputStream();
    }

    @Override
    public InputStream getErrorStream() {
      return InputStream.nullInputStream();
    }
  }
}
