package com.lexia.api.modules.expedientes.coactivas.honorarios;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PostLoad;
import jakarta.persistence.PostPersist;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.data.domain.Persistable;

/** Tasa de honorarios (sobre el abono) e IVA sobre los honorarios, con vigencia por tenant. */
@Entity
@Table(schema = "app", name = "coactiva_parametro_honorarios")
public class CoactivaParametroHonorarios implements Persistable<UUID> {

  @Id private UUID id;

  @Transient private boolean isNew = true;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "tasa_honorarios", nullable = false, precision = 5, scale = 2)
  private BigDecimal tasaHonorarios;

  @Column(name = "tasa_iva", nullable = false, precision = 5, scale = 2)
  private BigDecimal tasaIva;

  @Column(name = "vigente_desde", nullable = false)
  private LocalDate vigenteDesde;

  @Column(name = "vigente_hasta")
  private LocalDate vigenteHasta;

  @Column(name = "creado_por")
  private UUID creadoPor;

  @Column(name = "creado_at", nullable = false)
  private Instant creadoAt;

  @Column(name = "actualizado_por")
  private UUID actualizadoPor;

  @Column(name = "actualizado_at", nullable = false)
  private Instant actualizadoAt;

  public static CoactivaParametroHonorarios abrir(
      UUID tenantId,
      BigDecimal tasaHonorarios,
      BigDecimal tasaIva,
      LocalDate vigenteDesde,
      UUID userId) {
    CoactivaParametroHonorarios p = new CoactivaParametroHonorarios();
    p.id = UUID.randomUUID();
    p.tenantId = tenantId;
    p.tasaHonorarios = tasaHonorarios;
    p.tasaIva = tasaIva;
    p.vigenteDesde = vigenteDesde;
    Instant now = Instant.now();
    p.creadoAt = now;
    p.actualizadoAt = now;
    p.creadoPor = userId;
    p.actualizadoPor = userId;
    return p;
  }

  /** Cierra la vigencia; el último día vigente es {@code hasta}. */
  public void cerrarEl(LocalDate hasta, UUID userId) {
    if (hasta.isBefore(vigenteDesde)) {
      throw new IllegalArgumentException("La vigencia no puede cerrarse antes de empezar.");
    }
    this.vigenteHasta = hasta;
    this.actualizadoPor = userId;
    this.actualizadoAt = Instant.now();
  }

  /** Corrige las tasas de la vigencia abierta cuando se guarda el mismo día en que empezó. */
  public void cambiarTasas(BigDecimal tasaHonorarios, BigDecimal tasaIva, UUID userId) {
    this.tasaHonorarios = tasaHonorarios;
    this.tasaIva = tasaIva;
    this.actualizadoPor = userId;
    this.actualizadoAt = Instant.now();
  }

  public boolean vigenteEn(LocalDate fecha) {
    if (fecha.isBefore(vigenteDesde)) {
      return false;
    }
    return vigenteHasta == null || !fecha.isAfter(vigenteHasta);
  }

  public UUID getId() {
    return id;
  }

  public UUID getTenantId() {
    return tenantId;
  }

  public BigDecimal getTasaHonorarios() {
    return tasaHonorarios;
  }

  public BigDecimal getTasaIva() {
    return tasaIva;
  }

  public LocalDate getVigenteDesde() {
    return vigenteDesde;
  }

  public LocalDate getVigenteHasta() {
    return vigenteHasta;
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
