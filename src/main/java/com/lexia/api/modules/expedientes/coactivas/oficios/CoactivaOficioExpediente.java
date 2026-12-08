package com.lexia.api.modules.expedientes.coactivas.oficios;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/** Juicio cubierto por un oficio. SUGERIDO hasta que la abogada lo confirma. */
@Entity
@Table(schema = "app", name = "coactiva_oficio_expediente")
public class CoactivaOficioExpediente implements Persistable<UUID> {

  public static final String VINCULADO = "VINCULADO";
  public static final String SUGERIDO = "SUGERIDO";

  public static final String POR_JUICIO = "JUICIO";
  public static final String POR_CEDULA = "CEDULA";
  public static final String POR_FECHA_MEDIDA = "FECHA_MEDIDA";
  public static final String POR_FECHA_IA = "FECHA_IA";
  public static final String MANUAL = "MANUAL";

  @Id private UUID id;

  @Transient private boolean isNew = true;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "oficio_id", nullable = false)
  private UUID oficioId;

  @Column(name = "expediente_id", nullable = false)
  private UUID expedienteId;

  @Column(nullable = false, length = 12)
  private String estado;

  @Column(nullable = false, length = 24)
  private String motivo;

  @Column(name = "confirmado_por")
  private UUID confirmadoPor;

  @Column(name = "confirmado_at")
  private Instant confirmadoAt;

  @Column(name = "creado_at", nullable = false)
  private Instant creadoAt;

  protected CoactivaOficioExpediente() {}

  static CoactivaOficioExpediente vinculado(UUID tenantId, UUID oficioId, UUID expedienteId, String motivo, UUID usuario) {
    CoactivaOficioExpediente v = nuevo(tenantId, oficioId, expedienteId, motivo);
    v.confirmar(usuario);
    return v;
  }

  static CoactivaOficioExpediente sugerido(UUID tenantId, UUID oficioId, UUID expedienteId, String motivo) {
    CoactivaOficioExpediente v = nuevo(tenantId, oficioId, expedienteId, motivo);
    v.estado = SUGERIDO;
    return v;
  }

  private static CoactivaOficioExpediente nuevo(UUID tenantId, UUID oficioId, UUID expedienteId, String motivo) {
    CoactivaOficioExpediente v = new CoactivaOficioExpediente();
    v.id = UUID.randomUUID();
    v.tenantId = tenantId;
    v.oficioId = oficioId;
    v.expedienteId = expedienteId;
    v.motivo = motivo;
    v.creadoAt = Instant.now();
    return v;
  }

  void confirmar(UUID usuario) {
    this.estado = VINCULADO;
    this.confirmadoPor = usuario;
    this.confirmadoAt = Instant.now();
  }

  public boolean sugerido() {
    return SUGERIDO.equals(estado);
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

  public UUID getOficioId() {
    return oficioId;
  }

  public UUID getExpedienteId() {
    return expedienteId;
  }

  public String getEstado() {
    return estado;
  }

  public String getMotivo() {
    return motivo;
  }

  public UUID getConfirmadoPor() {
    return confirmadoPor;
  }

  public Instant getConfirmadoAt() {
    return confirmadoAt;
  }
}
