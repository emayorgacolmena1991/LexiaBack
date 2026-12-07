package com.lexia.api.modules.expedientes.coactivas.reportes;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/** Columnas del informe mensual que un usuario guardó con un nombre (V132). */
@Entity
@Table(schema = "app", name = "coactiva_informe_vista")
public class CoactivaInformeVista implements Persistable<UUID> {

  @Id private UUID id;

  @Transient private boolean isNew = true;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "user_id", nullable = false)
  private UUID userId;

  @Column(nullable = false, length = 60)
  private String nombre;

  /** Claves separadas por coma, en orden: {@code A,C,E,J}. */
  @Column(nullable = false, length = 400)
  private String columnas;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  protected CoactivaInformeVista() {}

  static CoactivaInformeVista create(UUID tenantId, UUID userId, String nombre, List<String> columnas) {
    CoactivaInformeVista v = new CoactivaInformeVista();
    v.id = UUID.randomUUID();
    v.tenantId = tenantId;
    v.userId = userId;
    v.nombre = nombre;
    v.createdAt = Instant.now();
    v.cambiarColumnas(columnas);
    return v;
  }

  void cambiarColumnas(List<String> claves) {
    this.columnas = String.join(",", claves);
    this.updatedAt = Instant.now();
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

  public String getNombre() {
    return nombre;
  }

  public List<String> getColumnas() {
    return Arrays.asList(columnas.split(","));
  }
}
