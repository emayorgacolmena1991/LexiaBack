package com.lexia.api.modules.notary;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

/** Escritura compartida con el bufete. Inmutable: se crea una vez y no se edita ni se borra. */
@Entity
@Table(schema = "control", name = "notary_escritura_compartida")
public class NotaryEscrituraCompartida {

  @Id private UUID id;

  @Column(name = "escritura_id", nullable = false, unique = true)
  private UUID escrituraId;

  @Column(name = "remision_id", nullable = false)
  private UUID remisionId;

  @Column(name = "compartida_por")
  private UUID compartidaPor;

  @Column(name = "compartida_en", nullable = false)
  private Instant compartidaEn;

  protected NotaryEscrituraCompartida() {}

  public static NotaryEscrituraCompartida of(UUID escrituraId, UUID remisionId, UUID compartidaPor) {
    NotaryEscrituraCompartida c = new NotaryEscrituraCompartida();
    c.id = UUID.randomUUID();
    c.escrituraId = escrituraId;
    c.remisionId = remisionId;
    c.compartidaPor = compartidaPor;
    c.compartidaEn = Instant.now();
    return c;
  }

  public UUID getId() {
    return id;
  }

  public UUID getEscrituraId() {
    return escrituraId;
  }

  public UUID getRemisionId() {
    return remisionId;
  }

  public Instant getCompartidaEn() {
    return compartidaEn;
  }
}
