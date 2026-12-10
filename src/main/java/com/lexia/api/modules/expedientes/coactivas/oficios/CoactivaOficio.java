package com.lexia.api.modules.expedientes.coactivas.oficios;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/** Un oficio del estudio (V134): número por tipo y año, uno o varios juicios. */
@Entity
@Table(schema = "app", name = "coactiva_oficio")
public class CoactivaOficio implements Persistable<UUID> {

  public static final String IMPORTADO = "IMPORTADO";
  public static final String LEXIA = "LEXIA";
  public static final String MANUAL = "MANUAL";

  /** Tipos del número. ANT, ATM, EMOV y CTE son tránsito (columnas V-Y del informe). */
  public static final String ORIGEN_IA = "IA";
  public static final Set<String> TIPOS = Set.of("SB", "SEPS", "LEV", "EMB", "MDT", "ANT", "ATM", "EMOV", "CTE", "EBI");
  public static final Set<String> TRANSITO = Set.of("ANT", "ATM", "EMOV", "CTE");

  @Id private UUID id;

  @Transient private boolean isNew = true;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(length = 8)
  private String tipo;

  @Column
  private Integer anio;

  @Column
  private Integer secuencial;

  @Column(name = "foja_inicio")
  private Integer fojaInicio;

  @Column(name = "foja_fin")
  private Integer fojaFin;

  @Column(nullable = false, length = 160)
  private String numero;

  @Column(name = "numero_normalizado", nullable = false, length = 160)
  private String numeroNormalizado;

  @Column(nullable = false, length = 12)
  private String origen;

  @Column(name = "pestana_origen", length = 60)
  private String pestanaOrigen;

  @Column(name = "clave_importacion", length = 300)
  private String claveImportacion;

  @Column(name = "sucursal_texto", length = 80)
  private String sucursalTexto;

  @Column(name = "oficina_codigo", length = 32)
  private String oficinaCodigo;

  @Column(length = 80)
  private String provincia;

  @Column(length = 200)
  private String objetivo;

  @Column(name = "entidad_destino", length = 200)
  private String entidadDestino;

  @Column(name = "proceso_texto", length = 200)
  private String procesoTexto;

  @Column(name = "fecha_providencia")
  private LocalDate fechaProvidencia;

  @Column(length = 40)
  private String parte;

  @Column(length = 300)
  private String coactivado;

  @Column(length = 20)
  private String cedula;

  @Column(name = "fecha_oficio")
  private LocalDate fechaOficio;

  @Column(name = "fecha_envio")
  private LocalDate fechaEnvio;

  @Column(name = "nro_tramite", length = 80)
  private String nroTramite;

  @Column(name = "respuesta_numero", length = 120)
  private String respuestaNumero;

  @Column(name = "respuesta_fecha")
  private LocalDate respuestaFecha;

  @Column(nullable = false)
  private boolean revision;

  @Column(name = "motivos_revision")
  private String motivosRevision;

  @Column(name = "editado_en_lexia", nullable = false)
  private boolean editadoEnLexia;

  @Column(name = "creado_por")
  private UUID creadoPor;

  @Column(name = "creado_at", nullable = false)
  private Instant creadoAt;

  @Column(name = "actualizado_por")
  private UUID actualizadoPor;

  @Column(name = "actualizado_at", nullable = false)
  private Instant actualizadoAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  protected CoactivaOficio() {}

  /** Oficio que la IA detectó y la abogada registró. Número en texto libre; no ocupa la secuencia. */
  static CoactivaOficio detectadoPorIa(UUID tenantId, String numero, Integer fojaInicio, Integer fojaFin, UUID usuario) {
    CoactivaOficio o = new CoactivaOficio();
    o.id = UUID.randomUUID();
    o.tenantId = tenantId;
    o.numero = recortar(numero, 160);
    o.numeroNormalizado = recortar(CoactivaOficioNumero.normalizar(numero), 160);
    o.fojaInicio = fojaInicio;
    o.fojaFin = fojaFin;
    o.origen = ORIGEN_IA;
    o.creadoPor = usuario;
    o.creadoAt = Instant.now();
    o.actualizadoPor = usuario;
    o.actualizadoAt = o.creadoAt;
    return o;
  }

  static CoactivaOficio create(UUID tenantId, CoactivaOficioNumero n, String literal, String origen, UUID usuario) {
    CoactivaOficio o = new CoactivaOficio();
    o.id = UUID.randomUUID();
    o.tenantId = tenantId;
    o.tipo = n.tipo();
    o.anio = n.anio();
    o.secuencial = n.secuencial();
    o.numero = recortar(literal == null ? n.texto() : literal.trim(), 160);
    o.numeroNormalizado = recortar(CoactivaOficioNumero.normalizar(o.numero), 160);
    o.origen = origen;
    o.creadoPor = usuario;
    o.creadoAt = Instant.now();
    o.actualizadoPor = usuario;
    o.actualizadoAt = o.creadoAt;
    return o;
  }

  /** Datos que trae una fila de la matriz; los que se editaron en Lexia no se pisan (lo decide quien llama). */
  void datosImportados(CoactivaOficioExcel.Oficio f, String oficinaCodigo, String clave) {
    this.pestanaOrigen = recortar(f.pestana(), 60);
    this.claveImportacion = recortar(clave, 300);
    this.sucursalTexto = recortar(f.sucursal(), 80);
    this.oficinaCodigo = oficinaCodigo;
    this.provincia = recortar(f.provincia(), 80);
    this.objetivo = recortar(f.objetivo(), 200);
    this.entidadDestino = recortar(f.entidadDestino(), 200);
    this.procesoTexto = recortar(f.proceso(), 200);
    this.fechaProvidencia = f.fechaProvidencia();
    this.parte = recortar(f.parte(), 40);
    this.coactivado = recortar(f.coactivado(), 300);
    this.cedula = recortar(f.cedula(), 20);
    this.fechaOficio = f.fechaOficio();
    this.fechaEnvio = f.fechaEnvio();
    this.nroTramite = recortar(f.tramite(), 80);
    this.respuestaNumero = recortar(f.respuestaNumero(), 120);
    this.respuestaFecha = f.respuestaFecha();
    this.actualizadoAt = Instant.now();
  }

  void marcarRevision(List<String> motivos) {
    Set<String> todos = new LinkedHashSet<>(motivos());
    todos.addAll(motivos);
    this.motivosRevision = todos.isEmpty() ? null : String.join("\n", todos);
    this.revision = !todos.isEmpty();
  }

  void limpiarRevision() {
    this.motivosRevision = null;
    this.revision = false;
  }

  /** Edición rápida desde Lexia: trámite, envío, respuesta. Desde aquí la reimportación no pisa el oficio. */
  void editar(
      String nroTramite, LocalDate fechaEnvio, String respuestaNumero, LocalDate respuestaFecha, UUID usuario) {
    this.nroTramite = recortar(nroTramite, 80);
    this.fechaEnvio = fechaEnvio;
    this.respuestaNumero = recortar(respuestaNumero, 120);
    this.respuestaFecha = respuestaFecha;
    tocar(usuario);
  }

  /** Corrige el número del oficio, sin cambiar su tipo. Lo pide la edición cuando la abogada cambia el número. */
  void cambiarNumero(CoactivaOficioNumero n, String literal, UUID usuario) {
    this.anio = n.anio();
    this.secuencial = n.secuencial();
    this.numero = recortar(literal.trim(), 160);
    this.numeroNormalizado = recortar(CoactivaOficioNumero.normalizar(this.numero), 160);
    tocar(usuario);
  }

  void datosNuevos(
      String oficinaCodigo, String sucursal, String objetivo, String entidadDestino, LocalDate fechaProvidencia,
      LocalDate fechaOficio) {
    this.oficinaCodigo = oficinaCodigo;
    this.sucursalTexto = recortar(sucursal, 80);
    this.objetivo = recortar(objetivo, 200);
    this.entidadDestino = recortar(entidadDestino, 200);
    this.fechaProvidencia = fechaProvidencia;
    this.fechaOficio = fechaOficio;
  }

  /** Ficha completa del alta desde el expediente. Vacíos permitidos; la sucursal solo cambia si viene con valor. */
  void datosCompletos(
      String proceso, String coactivado, String provincia, String sucursal, String nroTramite, LocalDate fechaEnvio,
      String respuestaNumero, LocalDate respuestaFecha, UUID usuario) {
    this.procesoTexto = recortar(proceso, 120);
    this.coactivado = recortar(coactivado, 200);
    this.provincia = recortar(provincia, 80);
    if (sucursal != null && !sucursal.isBlank()) {
      this.sucursalTexto = recortar(sucursal, 80);
    }
    this.nroTramite = recortar(nroTramite, 80);
    this.fechaEnvio = fechaEnvio;
    this.respuestaNumero = recortar(respuestaNumero, 120);
    this.respuestaFecha = respuestaFecha;
    tocar(usuario);
  }

  void tocar(UUID usuario) {
    this.editadoEnLexia = true;
    this.actualizadoPor = usuario;
    this.actualizadoAt = Instant.now();
  }

  public List<String> motivos() {
    return motivosRevision == null || motivosRevision.isBlank()
        ? List.of()
        : new ArrayList<>(Arrays.asList(motivosRevision.split("\n")));
  }

  /** Levantamientos: no son solicitud de retención ni de prohibición (no van a P-Y del informe). */
  public boolean esLevantamiento() {
    return "LEV".equals(tipo)
        || (objetivo != null && objetivo.toUpperCase(java.util.Locale.ROOT).contains("LEVANTAMIENTO"));
  }

  static String recortar(String s, int max) {
    if (s == null) {
      return null;
    }
    String t = s.trim();
    if (t.isEmpty()) {
      return null;
    }
    return t.length() <= max ? t : t.substring(0, max);
  }

  @Override
  public UUID getId() {
    return id;
  }

  @Override
  public boolean isNew() {
    return isNew;
  }

  @PostLoad
  @PostPersist
  void marcarPersistido() {
    this.isNew = false;
  }

  public UUID getTenantId() {
    return tenantId;
  }

  public String getTipo() {
    return tipo;
  }

  public Integer getAnio() {
    return anio;
  }

  public Integer getSecuencial() {
    return secuencial;
  }

  public Integer getFojaInicio() {
    return fojaInicio;
  }

  public Integer getFojaFin() {
    return fojaFin;
  }

  public String getNumero() {
    return numero;
  }

  public String getNumeroNormalizado() {
    return numeroNormalizado;
  }

  public String getOrigen() {
    return origen;
  }

  public String getPestanaOrigen() {
    return pestanaOrigen;
  }

  public String getClaveImportacion() {
    return claveImportacion;
  }

  public String getSucursalTexto() {
    return sucursalTexto;
  }

  public String getOficinaCodigo() {
    return oficinaCodigo;
  }

  public String getProvincia() {
    return provincia;
  }

  public String getObjetivo() {
    return objetivo;
  }

  public String getEntidadDestino() {
    return entidadDestino;
  }

  public String getProcesoTexto() {
    return procesoTexto;
  }

  public LocalDate getFechaProvidencia() {
    return fechaProvidencia;
  }

  public String getParte() {
    return parte;
  }

  public String getCoactivado() {
    return coactivado;
  }

  public String getCedula() {
    return cedula;
  }

  public LocalDate getFechaOficio() {
    return fechaOficio;
  }

  public LocalDate getFechaEnvio() {
    return fechaEnvio;
  }

  public String getNroTramite() {
    return nroTramite;
  }

  public String getRespuestaNumero() {
    return respuestaNumero;
  }

  public LocalDate getRespuestaFecha() {
    return respuestaFecha;
  }

  public boolean isRevision() {
    return revision;
  }

  public boolean isEditadoEnLexia() {
    return editadoEnLexia;
  }

  public UUID getCreadoPor() {
    return creadoPor;
  }

  public Instant getCreadoAt() {
    return creadoAt;
  }

  public UUID getActualizadoPor() {
    return actualizadoPor;
  }

  public Instant getActualizadoAt() {
    return actualizadoAt;
  }

  public Instant getDeletedAt() {
    return deletedAt;
  }
}
