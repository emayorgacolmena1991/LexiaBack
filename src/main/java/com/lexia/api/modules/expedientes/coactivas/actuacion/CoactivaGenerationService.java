package com.lexia.api.modules.expedientes.coactivas.actuacion;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.common.api.ApiException;
import com.lexia.api.common.storage.ArchivoStorage;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.CoactivaPermisos;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaActuacionDtos.ActuacionResponse;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaActuacionDtos.PreviewDocumentoRequest;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaActuacionDtos.PublicarDocumentoRequest;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaActuacionDtos.VariablesDocumentoResponse;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaPlantillaDataMapper.PlantillaDatos;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaVariableBinder.Resultado;
import com.lexia.api.modules.expedientes.coactivas.archivos.CoactivaArchivo;
import com.lexia.api.modules.expedientes.coactivas.archivos.CoactivaArchivoRepository;
import com.lexia.api.modules.expedientes.coactivas.archivos.CoactivaArchivoStorage;
import com.lexia.api.modules.expedientes.coactivas.archivos.CoactivaArchivoStorage.StoredFile;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpediente;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteService;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoService;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisis;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaAnalisisRepository;
import com.lexia.api.modules.expedientes.coactivas.ia.CoactivaDiagnosticoParser;
import com.lexia.api.modules.expedientes.minutas.DocxMinutaRenderer;
import com.lexia.api.modules.expedientes.minutas.DocxPdfConverter;
import com.lexia.api.modules.identity.AuthorizationService;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaGenerationService {

  private static final Pattern TIPO = Pattern.compile("[a-z0-9-]{1,64}");
  private static final Pattern TAG = Pattern.compile("[A-Za-z0-9_]{1,80}");
  private static final Pattern CRITICA =
      Pattern.compile(
          "(?i)(numero_juicio|numero_proceso|numero_operacion|nombre_deudor|cedula_deudor|"
              + "nombre_garante|cedula_garante|numero_resolucion_delegacion)");
  private static final Set<String> OPI = Set.of("OPI_EMITIDA", "NOTIFICACION_COA");
  private static final String PROVIDENCIA_ABONO = "honorarios-abono-providencia";
  /** Montos que dependen de las tasas, en la providencia y el informe por abono. */
  private static final Set<String> TAGS_HONORARIOS =
      Set.of("monto_honorarios", "monto_honorarios_letras", "valor", "iva", "total");
  private static final String PREFIJO = "templates/coactivas/";
  private static final Map<String, String> PLANTILLAS_VARIOS_ABONOS =
      Map.of(
          PROVIDENCIA_ABONO, PREFIJO + "FORMATO_PROV_COBRO_HONORARIOS_VARIOS_ABONOS_TEMPLATE.docx",
          "honorarios-abono-informe", PREFIJO + "INFORME_HONORARIOS_VARIOS_ABONOS_VARIABLES.docx");
  private static final String MIME_DOCX =
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
  private static final int MAX_VALOR = 500;
  private static final TypeReference<Map<String, String>> MAPA = new TypeReference<>() {};

  private final AuthorizationService authorization;
  private final CoactivaExpedienteService expedientes;
  private final CoactivaPlantillaRepository plantillas;
  private final CoactivaDocumentoDraftRepository drafts;
  private final CoactivaActuacionRepository actuaciones;
  private final CoactivaArchivoRepository archivos;
  private final CoactivaArchivoStorage storage;
  private final CoactivaPlantillaDataMapper mapper;
  private final CoactivaAnalisisRepository analisis;
  private final CoactivaDiagnosticoParser parser;
  private final CoactivaVariableBinder binder;
  private final DocxMinutaRenderer renderer;
  private final DocxPdfConverter pdf;
  private final ObjectMapper json;
  private final ArchivoStorage archivosStorage;
  private final CoactivaAbonoService abonos;
  private final ZoneId zona;

  public CoactivaGenerationService(
      AuthorizationService authorization,
      CoactivaExpedienteService expedientes,
      CoactivaPlantillaRepository plantillas,
      CoactivaDocumentoDraftRepository drafts,
      CoactivaActuacionRepository actuaciones,
      CoactivaArchivoRepository archivos,
      CoactivaArchivoStorage storage,
      CoactivaPlantillaDataMapper mapper,
      CoactivaAnalisisRepository analisis,
      CoactivaDiagnosticoParser parser,
      DocxMinutaRenderer renderer,
      DocxPdfConverter pdf,
      ObjectMapper json,
      ArchivoStorage archivosStorage,
      CoactivaAbonoService abonos,
      @Value("${lexia.coactivas.plantillas.zona-horaria:America/Guayaquil}") String zonaHoraria) {
    this.authorization = authorization;
    this.expedientes = expedientes;
    this.plantillas = plantillas;
    this.drafts = drafts;
    this.actuaciones = actuaciones;
    this.archivos = archivos;
    this.storage = storage;
    this.mapper = mapper;
    this.analisis = analisis;
    this.parser = parser;
    this.binder = new CoactivaVariableBinder();
    this.renderer = renderer;
    this.pdf = pdf;
    this.json = json;
    this.archivosStorage = archivosStorage;
    this.abonos = abonos;
    this.zona = ZoneId.of(zonaHoraria);
  }

  @Transactional
  public VariablesDocumentoResponse variables(UUID expedienteId, String tipo, Set<UUID> abonoIds) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    AuthPrincipal principal = AuthContext.require();
    Contexto ctx = contexto(principal.tenantId(), expedienteId, tipo, abonoIds);
    CoactivaDocumentoDraft draft =
        buscarBorrador(
                principal.tenantId(), expedienteId, ctx.tipo(), abonoIds)
            .orElseGet(
                () ->
                    drafts.save(
                        CoactivaDocumentoDraft.crear(
                            principal.tenantId(),
                            expedienteId,
                            ctx.plantilla().getId(),
                            ctx.tipo(),
                            principal.userId(), abonoIds)));
    Map<String, String> overrides = leerOverrides(draft.getOverrides());
    Resultado resuelto = resolver(ctx, overrides);
    // Con .docx generado, el payload queda como se imprimió: publicar lo compara con los valores de hoy.
    if (!CoactivaDocumentoDraft.LISTO.equals(draft.getStatus()) && draft.getStoragePath() == null) {
      draft.guardar(
          escribir(sinMarcador(resuelto.variables())),
          escribir(resuelto.datosExtraidos()),
          escribir(overrides),
          draft.getStoragePath(),
          resuelto.pendientes().size());
      drafts.save(draft);
    }
    return respuesta(draft, ctx.plantilla(), resuelto);
  }

  /** Payload persistido: sin null ni {@link CoactivaVariableBinder#NODATA}. Esos tags siguen en {@code pendientes}. */
  private static Map<String, String> sinMarcador(Map<String, String> variables) {
    Map<String, String> out = new LinkedHashMap<>();
    if (variables == null) {
      return out;
    }
    variables.forEach(
        (k, v) -> {
          String texto = CoactivaVariableBinder.limpio(v);
          if (k != null && texto != null) {
            out.put(k, texto);
          }
        });
    return out;
  }

  @Transactional
  public Preview previsualizar(UUID expedienteId, String tipo, PreviewDocumentoRequest request, Set<UUID> abonoIds) {
    authorization.requirePermission(CoactivaPermisos.GENERAR_DOCUMENTOS);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    Contexto ctx = contexto(tenantId, expedienteId, tipo, abonoIds);
    CoactivaDocumentoDraft draft =
        buscarBorrador(tenantId, expedienteId, ctx.tipo(), abonoIds)
            .orElseGet(
                () ->
                    drafts.save(
                        CoactivaDocumentoDraft.crear(
                            tenantId,
                            expedienteId,
                            ctx.plantilla().getId(),
                            ctx.tipo(),
                            principal.userId(), abonoIds)));
    Map<String, String> overrides = leerOverrides(draft.getOverrides());
    aplicar(overrides, ctx.tags(), request);
    Resultado resuelto = resolver(ctx, overrides);
    byte[] docx =
        conAnexos(renderer.renderPlantilla(ctx.ruta(), new LinkedHashMap<>(resuelto.variables())), ctx.datos());
    String stored = persistDocx(draft, ctx.plantilla().getNombre(), docx);
    draft.guardar(
        escribir(resuelto.variables()),
        escribir(resuelto.datosExtraidos()),
        escribir(overrides),
        stored,
        resuelto.pendientes().size());
    drafts.save(draft);
    DocxPdfConverter.Resultado vista = pdf.convertir(docx);
    return new Preview(
        draft.getId(),
        vista.pdf(),
        vista.conversor(),
        respuesta(draft, ctx.plantilla(), resuelto));
  }

  public record Preview(
      UUID draftId,
      byte[] pdf,
      DocxPdfConverter.Conversor conversor,
      VariablesDocumentoResponse variables) {}

  @Transactional(readOnly = true)
  public Descarga descargar(UUID draftId) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    AuthPrincipal principal = AuthContext.require();
    CoactivaDocumentoDraft draft =
        drafts
            .findByIdAndTenantId(draftId, principal.tenantId())
            .orElseThrow(() -> ApiException.notFound("Borrador no encontrado."));
    CoactivaPlantilla plantilla =
        plantillas
            .findByIdAndTenantIdAndActivoTrue(draft.getPlantillaId(), principal.tenantId())
            .orElseThrow(() -> ApiException.notFound("Plantilla no encontrada."));
    String nombre = nombreArchivo(plantilla.getNombre(), ".docx");
    return new Descarga(nombre, leerDocx(draft));
  }

  public record Descarga(String nombre, byte[] bytes) {}

  @Transactional
  public ActuacionResponse publicar(UUID expedienteId, String tipo, PublicarDocumentoRequest request, Set<UUID> abonoIds) {
    authorization.requirePermission(CoactivaPermisos.GENERAR_DOCUMENTOS);
    AuthPrincipal principal = AuthContext.require();
    UUID tenantId = principal.tenantId();
    Contexto ctx = contexto(tenantId, expedienteId, tipo, abonoIds);
    CoactivaDocumentoDraft draft =
        buscarBorrador(tenantId, expedienteId, ctx.tipo(), abonoIds)
            .orElseThrow(() -> ApiException.badRequest("Actualiza la previsualización antes de continuar a firma."));
    if (draft.getStoragePath() == null || draft.getStoragePath().isBlank()) {
      throw ApiException.badRequest("Actualiza la previsualización antes de continuar a firma.");
    }
    Resultado resuelto = resolver(ctx, leerOverrides(draft.getOverrides()));
    if (!abonoIds.isEmpty() && honorariosCambiaron(leerOverrides(draft.getPayload()), resuelto.variables())) {
      throw new ApiException(
          HttpStatus.CONFLICT,
          "HONORARIOS_DESACTUALIZADOS",
          "Los honorarios cambiaron desde la última vista previa. Revisa el documento actualizado y vuelve a continuar.");
    }
    List<String> criticas = criticas(resuelto.pendientes());
    boolean permitir = request != null && Boolean.TRUE.equals(request.permitirIncompleto());
    if (!criticas.isEmpty() && !permitir) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_ENTITY,
          "VARIABLES_CRITICAS",
          "Faltan datos críticos del documento.",
          List.of(),
          Map.of("variablesFaltantes", criticas));
    }
    byte[] pdfBytes = pdf.toPdf(leerDocx(draft));
    String nombre = nombreArchivo(ctx.plantilla().getNombre(), ".pdf");
    UUID archivoId = UUID.randomUUID();
    StoredFile stored = storage.storeBytes(tenantId, archivoId, nombre, pdfBytes);
    CoactivaArchivo archivo =
        CoactivaArchivo.create(
            archivoId,
            tenantId,
            "ACTUACION",
            nombre,
            "application/pdf",
            stored.size(),
            stored.sha256(),
            stored.path(),
            principal.userId());
    archivo.vincularExpediente(expedienteId);
    archivos.save(archivo);
    CoactivaActuacion actuacion =
        actuaciones.save(
            CoactivaActuacion.crear(
                tenantId, expedienteId, ctx.plantilla().getId(), archivoId, null, principal.userId()));
    if (!abonoIds.isEmpty() && PROVIDENCIA_ABONO.equals(ctx.tipo())) {
      abonos.fijarAlEmitir(ctx.expediente(), abonoIds);
    }
    draft.marcarListo(actuacion.getId());
    drafts.save(draft);
    expedientes.registrarEvento(
        tenantId,
        expedienteId,
        "ACTUACION",
        "Documento listo para firma: " + ctx.plantilla().getNombre(),
        criticas.isEmpty()
            ? "Estado GENERADO."
            : "Estado GENERADO. Campos críticos confirmados en "
                + CoactivaVariableBinder.NODATA
                + ": "
                + String.join(", ", criticas),
        principal.userId(),
        archivoId);
    ctx.expediente().setFechaUltimaActuacion(LocalDate.now(zona));
    ctx.expediente().touch(principal.userId());
    return new ActuacionResponse(actuacion.getId(), archivoId, actuacion.getEstado());
  }

  /** El .docx guardado se imprimió con otros honorarios (cambió una tasa después de la vista previa). */
  private static boolean honorariosCambiaron(Map<String, String> impresas, Map<String, String> actuales) {
    return TAGS_HONORARIOS.stream()
        .filter(actuales::containsKey)
        .anyMatch(tag -> !Objects.equals(impresas.get(tag), actuales.get(tag)));
  }

  /** Inserta los comprobantes del abono donde la plantilla tiene el campo de anexo. */
  private byte[] conAnexos(byte[] docx, PlantillaDatos datos) {
    java.util.List<byte[]> imagenes = new java.util.ArrayList<>();
    for (CoactivaArchivo archivo : datos.anexos()) {
      imagenes.add(storage.read(archivo));
    }
    return CoactivaAnexosImagen.insertar(docx, imagenes);
  }

  private Resultado resolver(Contexto ctx, Map<String, String> overrides) {
    PlantillaDatos datos = ctx.datos();
    return binder.resolver(
        ctx.tags(), capaIa(ctx.expediente(), datos), capaSistema(datos), overrides, LocalDate.now(zona));
  }

  private Map<String, String> capaIa(CoactivaExpediente expediente, PlantillaDatos datos) {
    Map<String, String> ia = new LinkedHashMap<>();
    analisis
        .findFirstByTenantIdAndExpedienteIdAndEstadoOrderByCreatedAtDesc(
            expediente.getTenantId(), expediente.getId(), CoactivaAnalisis.ANALIZADO)
        .map(a -> parser.parse(a.getResultado()))
        .filter(parse -> parse.diagnostico() != null)
        .map(parse -> parse.diagnostico().datosExtraidos())
        .map(CoactivaPlantillaDataMapper::normalizarExtraidos)
        .ifPresent(extraidos -> aplanar(extraidos, ia));
    // Mapper (ya normalizado + aliases de plantilla) prevalece sobre el OCR crudo aplanado.
    datos.valores()
        .forEach(
            (tag, valor) -> {
              if (CoactivaVariableBinder.esSistema(tag)) {
                return;
              }
              String texto = CoactivaVariableBinder.limpio(valor == null ? null : valor.toString());
              if (texto != null) {
                ia.put(tag, texto);
              }
            });
    return ia;
  }

  private static Map<String, String> capaSistema(PlantillaDatos datos) {
    Map<String, String> sistema = new LinkedHashMap<>();
    datos.valores()
        .forEach(
            (tag, valor) -> {
              if (!CoactivaVariableBinder.esSistema(tag)) {
                return;
              }
              String texto = CoactivaVariableBinder.limpio(valor == null ? null : valor.toString());
              if (texto != null) {
                sistema.put(tag, texto);
              }
            });
    return sistema;
  }

  private static void aplanar(Object node, Map<String, String> out) {
    if (!(node instanceof Map<?, ?> map)) {
      return;
    }
    for (Map.Entry<?, ?> entry : map.entrySet()) {
      String key = String.valueOf(entry.getKey());
      Object value = entry.getValue();
      if (value instanceof Map<?, ?>) {
        // Grupos anidados ya los expandió normalizarExtraidos; no aplastar hojas ambiguas (p. ej. total).
        continue;
      } else if (value instanceof Collection<?> lista) {
        List<String> partes = new ArrayList<>();
        for (Object item : lista) {
          if (item instanceof Map<?, ?>) {
            // Listas estructuradas (cuentas_embargadas) las resuelve el mapper; no pisar tags planos.
            continue;
          }
          String texto = CoactivaVariableBinder.limpio(item == null ? null : item.toString());
          if (texto != null) {
            partes.add(texto);
          }
        }
        if (!partes.isEmpty()) {
          out.putIfAbsent(key, String.join(", ", partes));
        }
      } else {
        String texto = CoactivaVariableBinder.limpio(value == null ? null : value.toString());
        if (texto != null) {
          out.put(key, texto);
        }
      }
    }
  }

  /** Borrador general del tipo (sin abonos), el de ese abono o el de ese conjunto de abonos. */
  private Optional<CoactivaDocumentoDraft> buscarBorrador(
      UUID tenantId, UUID expedienteId, String tipo, Set<UUID> abonoIds) {
    return switch (abonoIds.size()) {
      case 0 -> drafts.findByTenantIdAndExpedienteIdAndActuacionTipoAndAbonoIdIsNullAndAbonosClaveIsNull(
          tenantId, expedienteId, tipo);
      case 1 -> drafts.findByTenantIdAndExpedienteIdAndActuacionTipoAndAbonoId(
          tenantId, expedienteId, tipo, abonoIds.iterator().next());
      default -> drafts.findByTenantIdAndExpedienteIdAndActuacionTipoAndAbonosClave(
          tenantId, expedienteId, tipo, CoactivaDocumentoDraft.clave(abonoIds));
    };
  }

  private Contexto contexto(UUID tenantId, UUID expedienteId, String tipoRaw, Set<UUID> abonoIds) {
    String tipo = tipoRaw == null ? "" : tipoRaw.trim().toLowerCase(Locale.ROOT);
    if (!TIPO.matcher(tipo).matches()) {
      throw ApiException.badRequest("Tipo de actuación desconocido.");
    }
    CoactivaExpediente expediente = expedientes.require(tenantId, expedienteId);
    if (expediente.getEtapaVerificada() == null) {
      throw ApiException.badRequest("Confirma la etapa del expediente antes de generar la actuación.");
    }
    CoactivaPlantilla plantilla =
        plantillas
            .findByTenantIdAndCodigoAndActivoTrue(tenantId, tipo)
            .orElseThrow(() -> ApiException.notFound("Plantilla no encontrada."));
    // Un deudor puede abonar en cualquier etapa: los documentos por abono no exigen la de Honorarios.
    if (!PLANTILLAS_VARIOS_ABONOS.containsKey(tipo)
        && !compatible(plantilla.getEtapa(), expediente.getEtapaVerificada())) {
      throw new ApiException(
          HttpStatus.CONFLICT,
          "PLANTILLA_ETAPA",
          "La plantilla no corresponde a la etapa verificada del expediente.");
    }
    if (!abonoIds.isEmpty()) {
      abonos.validarSeleccion(expediente, abonoIds);
    }
    String ruta = abonoIds.size() > 1 ? rutaVariosAbonos(tipo) : ruta(plantilla);
    return new Contexto(
        expediente, plantilla, tipo, ruta, renderer.tags(ruta), mapper.mapear(expediente, abonoIds));
  }

  private record Contexto(
      CoactivaExpediente expediente,
      CoactivaPlantilla plantilla,
      String tipo,
      String ruta,
      List<String> tags,
      PlantillaDatos datos) {}

  private VariablesDocumentoResponse respuesta(
      CoactivaDocumentoDraft draft, CoactivaPlantilla plantilla, Resultado resuelto) {
    boolean conArchivo = draft != null && draft.getStoragePath() != null && !draft.getStoragePath().isBlank();
    return new VariablesDocumentoResponse(
        draft == null ? null : draft.getId(),
        plantilla.getCodigo(),
        plantilla.getNombre(),
        draft == null ? null : draft.getStatus(),
        resuelto.variables(),
        resuelto.pendientes(),
        resuelto.origenes(),
        resuelto.valoresExtraidos(),
        etiquetas(resuelto.variables().keySet()),
        resuelto.liquidacionVigente(),
        conArchivo ? "/api/v1/coactivas/actuaciones/" + draft.getId() + "/download" : null);
  }

  private static Map<String, String> etiquetas(Set<String> tags) {
    Map<String, String> out = new LinkedHashMap<>();
    for (String tag : tags) {
      String[] partes = tag.split("_");
      StringBuilder etiqueta = new StringBuilder();
      for (String parte : partes) {
        if (parte.isBlank()) {
          continue;
        }
        if (!etiqueta.isEmpty()) {
          etiqueta.append(' ');
        }
        etiqueta.append(Character.toUpperCase(parte.charAt(0))).append(parte.substring(1));
      }
      out.put(tag, etiqueta.toString());
    }
    return out;
  }

  private static List<String> criticas(List<String> pendientes) {
    return pendientes.stream().filter(tag -> CRITICA.matcher(tag).find()).toList();
  }

  private static void aplicar(Map<String, String> overrides, List<String> tags, PreviewDocumentoRequest request) {
    if (request == null) {
      return;
    }
    Set<String> permitidas = Set.copyOf(tags);
    if (request.restaurar() != null) {
      for (String tag : request.restaurar()) {
        if (tag != null) {
          overrides.remove(tag.trim());
        }
      }
    }
    if (request.variables() == null) {
      return;
    }
    for (Map.Entry<String, String> entry : request.variables().entrySet()) {
      String tag = entry.getKey() == null ? "" : entry.getKey().trim();
      if (!TAG.matcher(tag).matches() || !permitidas.contains(tag)) {
        continue;
      }
      String valor = entry.getValue() == null ? "" : entry.getValue().trim();
      overrides.put(tag, valor.length() > MAX_VALOR ? valor.substring(0, MAX_VALOR) : valor);
    }
  }

  private Map<String, String> leerOverrides(String raw) {
    if (raw == null || raw.isBlank()) {
      return new LinkedHashMap<>();
    }
    try {
      Map<String, String> leido = json.readValue(raw, MAPA);
      return leido == null ? new LinkedHashMap<>() : new LinkedHashMap<>(leido);
    } catch (IOException e) {
      return new LinkedHashMap<>();
    }
  }

  private String escribir(Map<String, String> valores) {
    try {
      return json.writeValueAsString(valores);
    } catch (JsonProcessingException e) {
      throw ApiException.badRequest("No se pudieron guardar las variables del documento.");
    }
  }

  /**
   * Clave nueva en cada render ({@code {tenant}/coactivas/borradores/{draftId}_{uuid}_{nombre}}):
   * nunca sobrescribe. Commit borra el .docx anterior del borrador; rollback, el nuevo.
   */
  String persistDocx(CoactivaDocumentoDraft draft, String nombre, byte[] bytes) {
    String safe = nombreArchivo(nombre, ".docx").replaceAll("[^a-zA-Z0-9._-]", "_");
    String clave =
        draft.getTenantId()
            + "/coactivas/borradores/"
            + draft.getId()
            + "_"
            + UUID.randomUUID()
            + "_"
            + safe;
    archivosStorage.guardar(clave, new ByteArrayInputStream(bytes), bytes.length, MIME_DOCX);
    archivosStorage.sustituirAlTerminar(clave, draft.getStoragePath());
    return clave;
  }

  byte[] leerDocx(CoactivaDocumentoDraft draft) {
    if (draft.getStoragePath() == null || draft.getStoragePath().isBlank()) {
      throw ApiException.badRequest("Todavía no hay un .docx generado.");
    }
    return archivosStorage.leer(draft.getStoragePath());
  }

  private static boolean compatible(String plantillaEtapa, String etapaVerificada) {
    return plantillaEtapa.equals(etapaVerificada)
        || (OPI.contains(plantillaEtapa) && OPI.contains(etapaVerificada));
  }

  /** Los mismos formatos por abono, con las frases del abono y del comprobante en plural. */
  private static String rutaVariosAbonos(String tipo) {
    String ruta = PLANTILLAS_VARIOS_ABONOS.get(tipo);
    if (ruta == null) {
      throw ApiException.badRequest("Este documento no admite varios abonos.");
    }
    return ruta;
  }

  private static String ruta(CoactivaPlantilla plantilla) {
    if (!plantilla.generable()) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_ENTITY,
          "PLANTILLA_SIN_DOCX",
          "El formato " + plantilla.getNombre() + " todavía no tiene una plantilla .docx asociada.");
    }
    String ruta = plantilla.getRutaDocx().trim();
    if (!ruta.startsWith(PREFIJO) || !ruta.endsWith(".docx") || ruta.contains("..")) {
      throw new ApiException(
          HttpStatus.UNPROCESSABLE_ENTITY, "PLANTILLA_RUTA_INVALIDA", "La ruta de la plantilla no es válida.");
    }
    return ruta;
  }

  private static String nombreArchivo(String nombre, String extension) {
    String base = nombre == null ? "actuacion" : nombre.replaceAll("(?i)\\.docx$", "").trim();
    if (base.isBlank()) {
      base = "actuacion";
    }
    return base + extension;
  }
}
