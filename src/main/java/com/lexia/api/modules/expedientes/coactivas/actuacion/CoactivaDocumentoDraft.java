package com.lexia.api.modules.expedientes.coactivas.actuacion;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.Table;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Collection;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(schema = "app", name = "coactiva_documento_draft")
public class CoactivaDocumentoDraft {

  public static final String BORRADOR = "BORRADOR";
  public static final String LISTO = "LISTO";

  @Id private UUID id;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "expediente_id", nullable = false)
  private UUID expedienteId;

  @Column(name = "plantilla_id", nullable = false)
  private UUID plantillaId;

  /** Abono al que corresponde el documento (providencia o informe de honorarios); null si no aplica. */
  @Column(name = "abono_id")
  private UUID abonoId;

  /** Identifica el conjunto de abonos cuando el documento cubre varios; null con uno o ninguno. */
  @Column(name = "abonos_clave", length = 64)
  private String abonosClave;

  @ElementCollection
  @CollectionTable(
      schema = "app",
      name = "coactiva_documento_draft_abono",
      joinColumns = @JoinColumn(name = "draft_id"))
  private Set<AbonoIncluido> abonosIncluidos = new HashSet<>();

  @Embeddable
  public record AbonoIncluido(
      @Column(name = "tenant_id", nullable = false) UUID tenantId,
      @Column(name = "abono_id", nullable = false) UUID abonoId) {}

  @Column(name = "actuacion_tipo", nullable = false, length = 64)
  private String actuacionTipo;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(columnDefinition = "jsonb")
  private String payload;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(name = "datos_extraidos", columnDefinition = "jsonb")
  private String datosExtraidos;

  @JdbcTypeCode(SqlTypes.JSON)
  @Column(columnDefinition = "jsonb")
  private String overrides;

  @Column(name = "storage_path", length = 1024)
  private String storagePath;

  @Column(name = "variables_pendientes_count", nullable = false)
  private int variablesPendientesCount;

  @Column(nullable = false, length = 24)
  private String status = BORRADOR;

  @Column(name = "actuacion_id")
  private UUID actuacionId;

  @Column(name = "created_by")
  private UUID createdBy;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  public static CoactivaDocumentoDraft crear(
      UUID tenantId, UUID expedienteId, UUID plantillaId, String actuacionTipo, UUID createdBy) {
    return crear(tenantId, expedienteId, plantillaId, actuacionTipo, createdBy, Set.of());
  }

  public static CoactivaDocumentoDraft crear(
      UUID tenantId,
      UUID expedienteId,
      UUID plantillaId,
      String actuacionTipo,
      UUID createdBy,
      Set<UUID> abonoIds) {
    CoactivaDocumentoDraft draft = new CoactivaDocumentoDraft();
    if (abonoIds.size() == 1) {
      draft.abonoId = abonoIds.iterator().next();
    } else if (!abonoIds.isEmpty()) {
      draft.abonosClave = clave(abonoIds);
      abonoIds.forEach(id -> draft.abonosIncluidos.add(new AbonoIncluido(tenantId, id)));
    }
    draft.id = UUID.randomUUID();
    draft.tenantId = tenantId;
    draft.expedienteId = expedienteId;
    draft.plantillaId = plantillaId;
    draft.actuacionTipo = actuacionTipo;
    draft.createdBy = createdBy;
    draft.status = BORRADOR;
    Instant now = Instant.now();
    draft.createdAt = now;
    draft.updatedAt = now;
    return draft;
  }

  /** Clave del conjunto de abonos: no depende del orden en que se eligieron. */
  public static String clave(Collection<UUID> abonoIds) {
    String ids = abonoIds.stream().map(UUID::toString).sorted().collect(Collectors.joining(","));
    try {
      byte[] hash = MessageDigest.getInstance("SHA-256").digest(ids.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash);
    } catch (NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  /** Abonos que cubre el documento: uno, varios o ninguno. */
  public Set<UUID> getAbonoIds() {
    return abonoId != null
        ? Set.of(abonoId)
        : abonosIncluidos.stream().map(AbonoIncluido::abonoId).collect(Collectors.toUnmodifiableSet());
  }

  public UUID getAbonoId() {
    return abonoId;
  }

  public UUID getId() {
    return id;
  }

  public UUID getTenantId() {
    return tenantId;
  }

  public UUID getExpedienteId() {
    return expedienteId;
  }

  public UUID getPlantillaId() {
    return plantillaId;
  }

  public String getActuacionTipo() {
    return actuacionTipo;
  }

  public String getPayload() {
    return payload;
  }

  public String getDatosExtraidos() {
    return datosExtraidos;
  }

  public String getOverrides() {
    return overrides;
  }

  public String getStoragePath() {
    return storagePath;
  }

  public int getVariablesPendientesCount() {
    return variablesPendientesCount;
  }

  public String getStatus() {
    return status;
  }

  public UUID getActuacionId() {
    return actuacionId;
  }

  public void guardar(
      String payload,
      String datosExtraidos,
      String overrides,
      String storagePath,
      int variablesPendientesCount) {
    this.payload = payload;
    this.datosExtraidos = datosExtraidos;
    this.overrides = overrides;
    this.storagePath = storagePath;
    this.variablesPendientesCount = variablesPendientesCount;
    this.status = BORRADOR;
    this.updatedAt = Instant.now();
  }

  public void marcarListo(UUID actuacionId) {
    this.actuacionId = actuacionId;
    this.status = LISTO;
    this.updatedAt = Instant.now();
  }
}
