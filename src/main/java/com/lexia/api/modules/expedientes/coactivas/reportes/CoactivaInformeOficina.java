package com.lexia.api.modules.expedientes.coactivas.reportes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.springframework.data.domain.Persistable;

/** Una oficina agregada al informe mensual, con la foto de sus filas (V131). */
@Entity
@Table(schema = "app", name = "coactiva_informe_oficina")
public class CoactivaInformeOficina implements Persistable<UUID> {

  @Id private UUID id;

  @Transient private boolean isNew = true;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "informe_id", nullable = false)
  private UUID informeId;

  @Column(name = "oficina_codigo", nullable = false, length = 32)
  private String oficinaCodigo;

  /** Las filas de BASE GENERAL serializadas por {@link CoactivaInformeFoto}. */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false, columnDefinition = "jsonb")
  private String filas;

  @Column(nullable = false)
  private int total;

  @Column(name = "sin_etapa", nullable = false)
  private int sinEtapa;

  @Column(name = "agregado_por")
  private UUID agregadoPor;

  @Column(name = "agregado_at", nullable = false)
  private Instant agregadoAt;

  @Column(name = "actualizado_por")
  private UUID actualizadoPor;

  @Column(name = "actualizado_at", nullable = false)
  private Instant actualizadoAt;

  protected CoactivaInformeOficina() {}

  static CoactivaInformeOficina create(
      UUID tenantId, UUID informeId, String oficinaCodigo, String filas, int total, int sinEtapa, UUID usuario) {
    CoactivaInformeOficina o = new CoactivaInformeOficina();
    o.id = UUID.randomUUID();
    o.tenantId = tenantId;
    o.informeId = informeId;
    o.oficinaCodigo = oficinaCodigo;
    o.agregadoPor = usuario;
    o.agregadoAt = Instant.now();
    o.actualizar(filas, total, sinEtapa, usuario);
    return o;
  }

  void actualizar(String filas, int total, int sinEtapa, UUID usuario) {
    this.filas = filas;
    this.total = total;
    this.sinEtapa = sinEtapa;
    this.actualizadoPor = usuario;
    this.actualizadoAt = Instant.now();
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

  public UUID getInformeId() {
    return informeId;
  }

  public String getOficinaCodigo() {
    return oficinaCodigo;
  }

  public String getFilas() {
    return filas;
  }

  public int getTotal() {
    return total;
  }

  public int getSinEtapa() {
    return sinEtapa;
  }

  public UUID getAgregadoPor() {
    return agregadoPor;
  }

  public Instant getAgregadoAt() {
    return agregadoAt;
  }

  public UUID getActualizadoPor() {
    return actualizadoPor;
  }

  public Instant getActualizadoAt() {
    return actualizadoAt;
  }
}
