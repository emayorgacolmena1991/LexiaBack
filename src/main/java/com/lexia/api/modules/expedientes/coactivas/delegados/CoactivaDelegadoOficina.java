package com.lexia.api.modules.expedientes.coactivas.delegados;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/**
 * Agencia que atiende un delegado, con vigencia (V131). Una asignación no se edita ni se borra:
 * se cierra con {@code vigenteHasta} y se abre otra, para que los informes de meses pasados
 * salgan con el delegado que correspondía.
 */
@Entity
@Table(schema = "app", name = "coactiva_delegado_oficina")
public class CoactivaDelegadoOficina implements Persistable<UUID> {

  @Id private UUID id;

  @Transient private boolean isNew = true;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "delegado_id", nullable = false)
  private UUID delegadoId;

  @Column(name = "oficina_codigo", nullable = false, length = 32)
  private String oficinaCodigo;

  @Column(name = "vigente_desde", nullable = false)
  private LocalDate vigenteDesde;

  @Column(name = "vigente_hasta")
  private LocalDate vigenteHasta;

  @Column(name = "created_by")
  private UUID createdBy;

  protected CoactivaDelegadoOficina() {}

  public static CoactivaDelegadoOficina create(
      UUID tenantId, UUID delegadoId, String oficinaCodigo, LocalDate desde, UUID usuario) {
    CoactivaDelegadoOficina row = new CoactivaDelegadoOficina();
    row.id = UUID.randomUUID();
    row.tenantId = tenantId;
    row.delegadoId = delegadoId;
    row.oficinaCodigo = oficinaCodigo;
    row.vigenteDesde = desde;
    row.createdBy = usuario;
    return row;
  }

  /** Vigente el día {@code fecha} (ambos extremos incluidos). */
  public boolean vigenteEn(LocalDate fecha) {
    return !vigenteDesde.isAfter(fecha) && (vigenteHasta == null || !vigenteHasta.isBefore(fecha));
  }

  /** Último día en que el delegado atiende la agencia. */
  void cerrar(LocalDate hasta) {
    this.vigenteHasta = hasta;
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

  public UUID getDelegadoId() {
    return delegadoId;
  }

  public String getOficinaCodigo() {
    return oficinaCodigo;
  }

  public LocalDate getVigenteDesde() {
    return vigenteDesde;
  }

  public LocalDate getVigenteHasta() {
    return vigenteHasta;
  }
}
