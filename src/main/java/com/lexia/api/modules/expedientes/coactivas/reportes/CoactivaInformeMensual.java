package com.lexia.api.modules.expedientes.coactivas.reportes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.time.YearMonth;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/** El informe mensual del estudio (V131): uno por mes, armado oficina por oficina. */
@Entity
@Table(schema = "app", name = "coactiva_informe_mensual")
public class CoactivaInformeMensual implements Persistable<UUID> {

  public static final String BORRADOR = "BORRADOR";
  public static final String ENTREGADO = "ENTREGADO";

  @Id private UUID id;

  @Transient private boolean isNew = true;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(nullable = false, length = 7)
  private String periodo;

  @Column(nullable = false, length = 12)
  private String estado;

  @Column(name = "creado_por")
  private UUID creadoPor;

  @Column(name = "creado_at", nullable = false)
  private Instant creadoAt;

  @Column(name = "entregado_por")
  private UUID entregadoPor;

  @Column(name = "entregado_at")
  private Instant entregadoAt;

  protected CoactivaInformeMensual() {}

  static CoactivaInformeMensual create(UUID tenantId, YearMonth periodo, UUID usuario) {
    CoactivaInformeMensual i = new CoactivaInformeMensual();
    i.id = UUID.randomUUID();
    i.tenantId = tenantId;
    i.periodo = periodo.toString();
    i.estado = BORRADOR;
    i.creadoPor = usuario;
    i.creadoAt = Instant.now();
    return i;
  }

  void entregar(UUID usuario) {
    this.estado = ENTREGADO;
    this.entregadoPor = usuario;
    this.entregadoAt = Instant.now();
  }

  public boolean entregado() {
    return ENTREGADO.equals(estado);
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

  public String getPeriodo() {
    return periodo;
  }

  public String getEstado() {
    return estado;
  }

  public UUID getCreadoPor() {
    return creadoPor;
  }

  public Instant getCreadoAt() {
    return creadoAt;
  }

  public UUID getEntregadoPor() {
    return entregadoPor;
  }

  public Instant getEntregadoAt() {
    return entregadoAt;
  }
}
