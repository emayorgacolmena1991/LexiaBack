package com.lexia.api.modules.expedientes.coactivas.oficios;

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

/** Una línea de un oficio de embargo: banco, cuentas, monto, trámite y gestión de honorarios. */
@Entity
@Table(schema = "app", name = "coactiva_oficio_embargo")
public class CoactivaOficioEmbargo implements Persistable<UUID> {

  @Id private UUID id;

  @Transient private boolean isNew = true;

  @Column(name = "tenant_id", nullable = false)
  private UUID tenantId;

  @Column(name = "oficio_id", nullable = false)
  private UUID oficioId;

  @Column(nullable = false)
  private int orden;

  private BigDecimal monto;

  @Column(name = "entidad_financiera", length = 160)
  private String entidadFinanciera;

  @Column(name = "oficio_banco", length = 120)
  private String oficioBanco;

  @Column(length = 400)
  private String cuentas;

  @Column(name = "nro_tramite", length = 80)
  private String nroTramite;

  @Column(name = "fecha_oficio")
  private LocalDate fechaOficio;

  @Column(name = "fecha_envio")
  private LocalDate fechaEnvio;

  private Boolean transferido;

  @Column(length = 300)
  private String gestion;

  @Column(name = "actualizado_por")
  private UUID actualizadoPor;

  @Column(name = "actualizado_at", nullable = false)
  private Instant actualizadoAt;

  protected CoactivaOficioEmbargo() {}

  static CoactivaOficioEmbargo de(UUID tenantId, UUID oficioId, int orden, CoactivaOficioExcel.LineaEmbargo l) {
    CoactivaOficioEmbargo e = new CoactivaOficioEmbargo();
    e.id = UUID.randomUUID();
    e.tenantId = tenantId;
    e.oficioId = oficioId;
    e.orden = orden;
    e.monto = l.monto();
    e.entidadFinanciera = CoactivaOficio.recortar(l.entidadFinanciera(), 160);
    e.oficioBanco = CoactivaOficio.recortar(l.oficioBanco(), 120);
    e.cuentas = CoactivaOficio.recortar(l.cuentas(), 400);
    e.nroTramite = CoactivaOficio.recortar(l.tramite(), 80);
    e.fechaOficio = l.fechaOficio();
    e.fechaEnvio = l.fechaEnvio();
    e.transferido = l.transferido();
    e.gestion = CoactivaOficio.recortar(l.gestion(), 300);
    e.actualizadoAt = Instant.now();
    return e;
  }

  /** Línea nueva desde la ficha completa; sin fecha de oficio (esa va en el oficio). */
  static CoactivaOficioEmbargo nueva(
      UUID tenantId, UUID oficioId, int orden, BigDecimal monto, String entidadFinanciera, String oficioBanco,
      String cuentas, String nroTramite, LocalDate fechaEnvio, Boolean transferido, String gestion) {
    CoactivaOficioEmbargo e = new CoactivaOficioEmbargo();
    e.id = UUID.randomUUID();
    e.tenantId = tenantId;
    e.oficioId = oficioId;
    e.orden = orden;
    e.monto = monto;
    e.entidadFinanciera = CoactivaOficio.recortar(entidadFinanciera, 160);
    e.oficioBanco = CoactivaOficio.recortar(oficioBanco, 120);
    e.cuentas = CoactivaOficio.recortar(cuentas, 400);
    e.nroTramite = CoactivaOficio.recortar(nroTramite, 80);
    e.fechaEnvio = fechaEnvio;
    e.transferido = transferido;
    e.gestion = CoactivaOficio.recortar(gestion, 300);
    e.actualizadoAt = Instant.now();
    return e;
  }

  void editar(String nroTramite, LocalDate fechaEnvio, Boolean transferido, String gestion, UUID usuario) {
    this.nroTramite = CoactivaOficio.recortar(nroTramite, 80);
    this.fechaEnvio = fechaEnvio;
    this.transferido = transferido;
    this.gestion = CoactivaOficio.recortar(gestion, 300);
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

  public UUID getTenantId() {
    return tenantId;
  }

  public UUID getOficioId() {
    return oficioId;
  }

  public int getOrden() {
    return orden;
  }

  public BigDecimal getMonto() {
    return monto;
  }

  public String getEntidadFinanciera() {
    return entidadFinanciera;
  }

  public String getOficioBanco() {
    return oficioBanco;
  }

  public String getCuentas() {
    return cuentas;
  }

  public String getNroTramite() {
    return nroTramite;
  }

  public LocalDate getFechaOficio() {
    return fechaOficio;
  }

  public LocalDate getFechaEnvio() {
    return fechaEnvio;
  }

  public Boolean getTransferido() {
    return transferido;
  }

  public String getGestion() {
    return gestion;
  }
}
