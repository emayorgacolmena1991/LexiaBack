package com.lexia.api.modules.expedientes.coactivas.expediente;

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

/** Ítem del checklist validado por la abogada (a mano o aceptando la detección de IA). */
@Entity
@Table(schema = "app", name = "coactiva_checklist_validacion")
public class CoactivaChecklistValidacion implements Persistable<UUID> {

  public static final String ORIGEN_IA = "IA";
  public static final String ORIGEN_MANUAL = "MANUAL";

  @Id private UUID id;

  @Transient private boolean isNew = true;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "expediente_id", nullable = false)
  private UUID expedienteId;

  @Column(name = "item_codigo", nullable = false, length = 40)
  private String itemCodigo;

  @Column(nullable = false, length = 12)
  private String origen;

  @Column(name = "validado_por", nullable = false)
  private UUID validadoPor;

  @Column(name = "validado_at", nullable = false)
  private Instant validadoAt;

  protected CoactivaChecklistValidacion() {}

  static CoactivaChecklistValidacion nueva(
      UUID tenantId, UUID expedienteId, String itemCodigo, String origen, UUID usuario) {
    CoactivaChecklistValidacion v = new CoactivaChecklistValidacion();
    v.id = UUID.randomUUID();
    v.tenantId = tenantId;
    v.expedienteId = expedienteId;
    v.itemCodigo = itemCodigo;
    v.origen = origen;
    v.validadoPor = usuario;
    v.validadoAt = Instant.now();
    return v;
  }

  public String getItemCodigo() {
    return itemCodigo;
  }

  public String getOrigen() {
    return origen;
  }

  public UUID getValidadoPor() {
    return validadoPor;
  }

  public Instant getValidadoAt() {
    return validadoAt;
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
  void marcarNoNueva() {
    this.isNew = false;
  }
}
