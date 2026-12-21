package com.lexia.api.modules.expedientes.coactivas.honorarios;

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

/** Comprobante (imagen) adjunto a un abono. El archivo vive en {@code coactiva_archivo}. */
@Entity
@Table(schema = "app", name = "coactiva_abono_anexo")
public class CoactivaAbonoAnexo implements Persistable<UUID> {

  @Id private UUID id;

  @Transient private boolean isNew = true;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "abono_id", nullable = false)
  private UUID abonoId;

  @Column(name = "archivo_id", nullable = false)
  private UUID archivoId;

  @Column(nullable = false)
  private int orden;

  @Column(name = "creado_por")
  private UUID creadoPor;

  @Column(name = "creado_at", nullable = false)
  private Instant creadoAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  public static CoactivaAbonoAnexo vincular(
      UUID tenantId, UUID abonoId, UUID archivoId, int orden, UUID userId) {
    CoactivaAbonoAnexo a = new CoactivaAbonoAnexo();
    a.id = UUID.randomUUID();
    a.tenantId = tenantId;
    a.abonoId = abonoId;
    a.archivoId = archivoId;
    a.orden = orden;
    a.creadoPor = userId;
    a.creadoAt = Instant.now();
    return a;
  }

  public void quitar() {
    this.deletedAt = Instant.now();
  }

  public UUID getId() {
    return id;
  }

  public UUID getAbonoId() {
    return abonoId;
  }

  public UUID getArchivoId() {
    return archivoId;
  }

  public int getOrden() {
    return orden;
  }

  public Instant getCreadoAt() {
    return creadoAt;
  }

  @Override
  public boolean isNew() {
    return isNew;
  }

  @PostLoad
  @PostPersist
  void markNotNew() {
    this.isNew = false;
  }
}
