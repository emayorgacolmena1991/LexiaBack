package com.lexia.api.modules.expedientes.documentos;

import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.TipoPermitidoDTO;
import com.lexia.api.modules.expedientes.documentos.CaseDocumentoStore.CaseFileContext;
import com.lexia.api.modules.expedientes.documentos.CaseDocumentoStore.ClasificacionActual;
import com.lexia.api.modules.ia.llm.AnalisisDocumentoService;
import com.lexia.api.modules.ia.llm.AnalisisDocumentoService.ClasificacionDocumento;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Clasificación automática del tipo documental con el texto OCR, justo después de extraerlo. En un
 * expediente el estado vive en {@code app.document}; en un borrador, en su documento en memoria, y
 * pasa al {@code LegalDocument} en la promoción. Nunca rompe el OCR: si el LLM falla, el documento
 * queda en ERROR y el usuario lo clasifica a mano.
 */
@Service
public class ClasificacionDocumentoService {

  private static final Logger LOG = LoggerFactory.getLogger(ClasificacionDocumentoService.class);
  public static final String OTRO = LegalDocument.TIPO_OTRO;
  static final int MAX_CARACTERES = 4000;

  private final CaseDocumentoStore caseDocs;
  private final CargaDocumentoService carga;
  private final ObjectProvider<AnalisisDocumentoService> llm;
  private final ObjectProvider<DocumentClasificacionMemoriaService> memoria;
  private final BigDecimal umbral;
  private final Duration timeout;

  public ClasificacionDocumentoService(
      CaseDocumentoStore caseDocs,
      CargaDocumentoService carga,
      ObjectProvider<AnalisisDocumentoService> llm,
      ObjectProvider<DocumentClasificacionMemoriaService> memoria,
      @Value("${lexia.clasificacion.umbral:0.8}") double umbral,
      @Value("${lexia.clasificacion.timeout-ms:8000}") long timeoutMs) {
    this.caseDocs = caseDocs;
    this.carga = carga;
    this.llm = llm;
    this.memoria = memoria;
    this.umbral = BigDecimal.valueOf(umbral);
    this.timeout = Duration.ofMillis(Math.max(1000, timeoutMs));
  }

  /** ASIGNAR: upload y OCR normal. SOLO_DETECTAR: reemplazo; el documento conserva su tipo. */
  public enum Modo {
    ASIGNAR,
    SOLO_DETECTAR
  }

  /**
   * @param tipoAsignado tipo que quedó en el documento por esta clasificación (null si no asignó).
   * @param tipoDetectado lo que propuso el LLM (normalizado a la lista u {@code OTRO}).
   * @param tipoVigente tipo del documento después de clasificar.
   */
  public record Resultado(
      String estado, String tipoAsignado, String tipoDetectado, BigDecimal confianza, String tipoVigente) {

    public static final Resultado OMITIDO = new Resultado(null, null, null, null, null);

    public boolean ejecutado() {
      return estado != null;
    }
  }

  /** Dónde vive el estado: {@code app.document} (expediente) o el documento del borrador en RAM. */
  private interface Destino {
    ClasificacionActual actual();

    String aplicar(
        String tipo, BigDecimal confianza, String modelo, String estado, boolean asignar, String descripcion);

    void error();
  }

  /** {@code null} si no hay nada que clasificar: escaneado (tipo fijo) o documento inexistente. */
  private Destino destino(String idExpediente, String idDocumento) {
    CaseFileContext ctx = caseDocs.context(idExpediente);
    if (ctx != null) {
      if (ctx.ingestionMode().isFisicoEscaneado()) {
        return null;
      }
      return new Destino() {
        @Override
        public ClasificacionActual actual() {
          return caseDocs.clasificacionActual(ctx, idDocumento);
        }

        @Override
        public String aplicar(
            String tipo,
            BigDecimal confianza,
            String modelo,
            String estado,
            boolean asignar,
            String descripcion) {
          return caseDocs.aplicarClasificacion(
              ctx, idDocumento, tipo, confianza, modelo, estado, asignar, descripcion);
        }

        @Override
        public void error() {
          caseDocs.registrarErrorClasificacion(ctx, idDocumento, null);
        }
      };
    }
    ClasificacionActual borrador =
        carga.clasificacionActualBorrador(idExpediente, idDocumento).orElse(null);
    if (borrador == null) {
      return null;
    }
    return new Destino() {
      @Override
      public ClasificacionActual actual() {
        return borrador;
      }

      @Override
      public String aplicar(
          String tipo,
          BigDecimal confianza,
          String modelo,
          String estado,
          boolean asignar,
          String descripcion) {
        // El borrador no guarda la descripción de OTRO todavía: pendiente (ver DECISIONES.md).
        return carga.aplicarClasificacionBorrador(
            idExpediente, idDocumento, tipo, confianza, modelo, estado, asignar);
      }

      @Override
      public void error() {
        carga.registrarErrorClasificacionBorrador(idExpediente, idDocumento, null);
      }
    };
  }

  /**
   * Lo que propone el LLM, sin escribir nada. {@code estado}: OK, ERROR (el LLM falló) u OMITIDO
   * (escaneado, sin catálogo, sin texto, documento inexistente).
   */
  public record Deteccion(
      String estado, String tipo, BigDecimal confianza, String modelo, String descripcion) {

    public static final String OK = "OK";
    public static final String ERROR = "ERROR";
    public static final String OMITIDO = "OMITIDO";
    public static final Deteccion OMITIDA = new Deteccion(OMITIDO, null, null, null, null);

    public Deteccion(String estado, String tipo, BigDecimal confianza, String modelo) {
      this(estado, tipo, confianza, modelo, null);
    }

    public boolean ok() {
      return OK.equals(estado);
    }

    public boolean error() {
      return ERROR.equals(estado);
    }
  }

  public Resultado clasificar(String idExpediente, String idDocumento, String textoOcr, Modo modo) {
    if (!StringUtils.hasText(textoOcr)) {
      return Resultado.OMITIDO;
    }
    Destino destino = destino(idExpediente, idDocumento);
    if (destino == null) {
      return Resultado.OMITIDO;
    }
    ClasificacionActual actual = destino.actual();
    if (modo == Modo.ASIGNAR && actual.fijadoPorUsuario()) {
      return Resultado.OMITIDO;
    }
    Deteccion deteccion = consultar(idExpediente, idDocumento, textoOcr);
    return registrar(destino, idDocumento, deteccion, modo, actual);
  }

  /**
   * Reemplazo validado antes de guardar: consulta al LLM sin escribir nada. Si después se guarda,
   * {@link #registrarDeteccion} persiste esta misma detección (no se vuelve a llamar al LLM).
   */
  public Deteccion detectar(String idExpediente, String idDocumento, String textoOcr) {
    if (!StringUtils.hasText(textoOcr) || destino(idExpediente, idDocumento) == null) {
      return Deteccion.OMITIDA;
    }
    return consultar(idExpediente, idDocumento, textoOcr);
  }

  /** Persiste una detección previa en modo SOLO_DETECTAR (el documento conserva su tipo). */
  public Resultado registrarDeteccion(String idExpediente, String idDocumento, Deteccion deteccion) {
    if (deteccion == null || Deteccion.OMITIDO.equals(deteccion.estado())) {
      return Resultado.OMITIDO;
    }
    Destino destino = destino(idExpediente, idDocumento);
    if (destino == null) {
      return Resultado.OMITIDO;
    }
    return registrar(destino, idDocumento, deteccion, Modo.SOLO_DETECTAR, destino.actual());
  }

  /** Solo la llamada al LLM y la normalización a la lista cerrada. No escribe. */
  private Deteccion consultar(String idExpediente, String idDocumento, String textoOcr) {
    Catalogo catalogo = catalogoDelExpediente(idExpediente);
    List<String> tipos = catalogo.codigos();
    if (tipos.isEmpty()) {
      LOG.info("Clasificación omitida doc={}: el expediente no tiene catálogo de tipos", idDocumento);
      return Deteccion.OMITIDA;
    }
    AnalisisDocumentoService proveedor = llm.getIfAvailable();
    ClasificacionDocumento respuesta;
    String entrada = recortar(textoOcr);
    CaseDocumentoStore.CaseFileContext ctx = caseDocs.context(idExpediente);
    DocumentClasificacionMemoriaService memoriaSvc = memoria.getIfAvailable();
    if (ctx != null && memoriaSvc != null) {
      List<String> ejemplos = memoriaSvc.ejemplosClasificacion(ctx.tenantId(), 3);
      if (!ejemplos.isEmpty()) {
        entrada =
            String.join("\n\n", ejemplos)
                + "\n\n<documento_actual>\n"
                + entrada
                + "\n</documento_actual>";
      }
    }
    try {
      if (proveedor == null) {
        throw new IllegalStateException("Sin proveedor LLM.");
      }
      respuesta = proveedor.clasificarDocumento(entrada, tipos, timeout);
    } catch (RuntimeException e) {
      // Sin texto ni respuesta del documento en el log.
      LOG.warn(
          "Clasificación falló doc={}: {}; queda en ERROR para clasificación manual",
          idDocumento,
          e.getClass().getSimpleName());
      return new Deteccion(Deteccion.ERROR, null, null, null, null);
    }
    String tipo = normalizar(respuesta.tipo(), tipos, catalogo.porEtiqueta());
    return new Deteccion(
        Deteccion.OK,
        tipo,
        confianza(respuesta.confianza()),
        respuesta.modelo(),
        OTRO.equals(tipo) ? recortarDescripcion(respuesta.descripcion()) : null);
  }

  private Resultado registrar(
      Destino destino, String idDocumento, Deteccion deteccion, Modo modo, ClasificacionActual actual) {
    if (Deteccion.OMITIDO.equals(deteccion.estado())) {
      return Resultado.OMITIDO;
    }
    if (deteccion.error()) {
      destino.error();
      return new Resultado(LegalDocument.ESTADO_ERROR, null, null, null, actual.docType());
    }
    String tipo = deteccion.tipo();
    BigDecimal confianza = deteccion.confianza();
    boolean supera = confianza.compareTo(umbral) >= 0 && !OTRO.equals(tipo);
    String estado;
    boolean asignar;
    if (modo == Modo.SOLO_DETECTAR) {
      asignar = false;
      estado =
          tipo.equals(actual.docType())
              ? LegalDocument.ESTADO_CLASIFICADO
              : LegalDocument.ESTADO_POR_REVISAR;
    } else {
      asignar = supera;
      estado = supera ? LegalDocument.ESTADO_CLASIFICADO : LegalDocument.ESTADO_POR_REVISAR;
    }
    String vigente =
        destino.aplicar(tipo, confianza, deteccion.modelo(), estado, asignar, deteccion.descripcion());
    boolean asignado = asignar && tipo.equals(vigente);
    LOG.info(
        "Clasificación doc={} modo={} tipo={} confianza={} estado={} asignado={}",
        idDocumento,
        modo,
        tipo,
        confianza,
        estado,
        asignado);
    return new Resultado(estado, asignado ? tipo : null, tipo, confianza, vigente);
  }

  /** Códigos permitidos y, por etiqueta normalizada, su código (el LLM a veces devuelve la etiqueta). */
  record Catalogo(List<String> codigos, Map<String, String> porEtiqueta) {}

  private Catalogo catalogoDelExpediente(String idExpediente) {
    Set<String> codigos = new LinkedHashSet<>();
    Map<String, String> porEtiqueta = new LinkedHashMap<>();
    for (TipoPermitidoDTO tipo : carga.tiposPermitidos(idExpediente)) {
      if (tipo == null || !StringUtils.hasText(tipo.codigo()) || OTRO.equals(tipo.codigo().trim())) {
        continue;
      }
      String codigo = tipo.codigo().trim();
      codigos.add(codigo);
      if (StringUtils.hasText(tipo.nombre())) {
        porEtiqueta.putIfAbsent(claveEtiqueta(tipo.nombre()), codigo);
      }
    }
    return new Catalogo(List.copyOf(codigos), Map.copyOf(porEtiqueta));
  }

  static String normalizar(String tipo, List<String> tipos) {
    return normalizar(tipo, tipos, Map.of());
  }

  /** Acepta el código exacto o la etiqueta del catálogo (sin tildes ni mayúsculas); si no, OTRO. */
  static String normalizar(String tipo, List<String> tipos, Map<String, String> porEtiqueta) {
    String t = tipo == null ? "" : tipo.trim();
    if (tipos.contains(t)) {
      return t;
    }
    String codigo = porEtiqueta.get(claveEtiqueta(t));
    return codigo != null ? codigo : OTRO;
  }

  static String claveEtiqueta(String texto) {
    String sinTildes = Normalizer.normalize(texto, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
    return sinTildes.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
  }

  static BigDecimal confianza(double valor) {
    double acotada = Double.isNaN(valor) ? 0 : Math.max(0, Math.min(1, valor));
    return BigDecimal.valueOf(acotada).setScale(3, RoundingMode.HALF_UP);
  }

  /** Texto libre del LLM para OTRO: sin espacios dobles, máximo lo que admite la columna. */
  static String recortarDescripcion(String texto) {
    if (texto == null) {
      return null;
    }
    String limpio = texto.trim().replaceAll("\\s+", " ");
    if (limpio.isEmpty()) {
      return null;
    }
    return limpio.length() <= LegalDocument.MAX_DESCRIPCION_OTRO
        ? limpio
        : limpio.substring(0, LegalDocument.MAX_DESCRIPCION_OTRO);
  }

  static String recortar(String texto) {
    return texto.length() <= MAX_CARACTERES ? texto : texto.substring(0, MAX_CARACTERES);
  }
}
