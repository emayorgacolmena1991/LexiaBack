package com.lexia.api.modules.expedientes.coactivas.honorarios;

import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaHonorarios;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaHonorariosService.Tasas;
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

/**
 * Abono cobrado en un expediente. Los honorarios guardados son definitivos solo cuando se emite su
 * providencia; antes se leen con las tasas de hoy ({@link #conTasas}).
 */
@Entity
@Table(schema = "app", name = "coactiva_abono")
public class CoactivaAbono implements Persistable<UUID> {

  @Id private UUID id;

  @Transient private boolean isNew = true;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "expediente_id", nullable = false)
  private UUID expedienteId;

  @Column(nullable = false, precision = 12, scale = 2)
  private BigDecimal monto;

  @Column(nullable = false)
  private LocalDate fecha;

  @Column(nullable = false, length = 80)
  private String comprobante;

  @Column(name = "tasa_honorarios", nullable = false, precision = 5, scale = 2)
  private BigDecimal tasaHonorarios;

  @Column(name = "tasa_iva", nullable = false, precision = 5, scale = 2)
  private BigDecimal tasaIva;

  @Column(name = "honorarios_base", nullable = false, precision = 12, scale = 2)
  private BigDecimal honorariosBase;

  @Column(name = "honorarios_iva", nullable = false, precision = 12, scale = 2)
  private BigDecimal honorariosIva;

  @Column(name = "honorarios_total", nullable = false, precision = 12, scale = 2)
  private BigDecimal honorariosTotal;

  @Column(name = "creado_por")
  private UUID creadoPor;

  @Column(name = "creado_at", nullable = false)
  private Instant creadoAt;

  @Column(name = "deleted_at")
  private Instant deletedAt;

  public static CoactivaAbono registrar(
      UUID tenantId,
      UUID expedienteId,
      BigDecimal monto,
      LocalDate fecha,
      String comprobante,
      BigDecimal tasaHonorarios,
      BigDecimal tasaIva,
      BigDecimal honorariosBase,
      BigDecimal honorariosIva,
      BigDecimal honorariosTotal,
      UUID userId) {
    CoactivaAbono a = new CoactivaAbono();
    a.id = UUID.randomUUID();
    a.tenantId = tenantId;
    a.expedienteId = expedienteId;
    a.monto = monto;
    a.fecha = fecha;
    a.comprobante = comprobante;
    a.tasaHonorarios = tasaHonorarios;
    a.tasaIva = tasaIva;
    a.honorariosBase = honorariosBase;
    a.honorariosIva = honorariosIva;
    a.honorariosTotal = honorariosTotal;
    a.creadoPor = userId;
    a.creadoAt = Instant.now();
    return a;
  }

  /** Fija las tasas y el desglose de honorarios; el abono en sí no cambia. */
  void fijarTasas(Tasas tasas) {
    CoactivaHonorarios calculo =
        CoactivaHonorarios.desdeAbono(monto, tasas.tasaHonorarios(), tasas.tasaIva());
    this.tasaHonorarios = tasas.tasaHonorarios();
    this.tasaIva = tasas.tasaIva();
    this.honorariosBase = calculo.subtotal();
    this.honorariosIva = calculo.iva();
    this.honorariosTotal = calculo.total();
  }

  /** Copia para leer con otras tasas. No está en la sesión de JPA: nunca se guarda. */
  public CoactivaAbono conTasas(Tasas tasas) {
    CoactivaAbono copia = new CoactivaAbono();
    copia.id = id;
    copia.tenantId = tenantId;
    copia.expedienteId = expedienteId;
    copia.monto = monto;
    copia.fecha = fecha;
    copia.comprobante = comprobante;
    copia.creadoPor = creadoPor;
    copia.creadoAt = creadoAt;
    copia.isNew = false;
    copia.fijarTasas(tasas);
    return copia;
  }

  public UUID getId() {
    return id;
  }

  public UUID getExpedienteId() {
    return expedienteId;
  }

  public BigDecimal getMonto() {
    return monto;
  }

  public LocalDate getFecha() {
    return fecha;
  }

  public String getComprobante() {
    return comprobante;
  }

  public BigDecimal getTasaHonorarios() {
    return tasaHonorarios;
  }

  public BigDecimal getTasaIva() {
    return tasaIva;
  }

  public BigDecimal getHonorariosBase() {
    return honorariosBase;
  }

  public BigDecimal getHonorariosIva() {
    return honorariosIva;
  }

  public BigDecimal getHonorariosTotal() {
    return honorariosTotal;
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
