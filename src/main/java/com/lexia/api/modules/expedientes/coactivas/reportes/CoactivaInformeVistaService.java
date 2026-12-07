package com.lexia.api.modules.expedientes.coactivas.reportes;

import com.lexia.api.common.api.ApiException;
import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.coactivas.CoactivaPermisos;
import com.lexia.api.modules.identity.AuthorizationService;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Vistas guardadas del informe mensual: de cada usuario, dentro de su tenant. */
@Service
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaInformeVistaService {

  static final int MAX_VISTAS = 20;

  public record VistaItem(UUID id, String nombre, List<String> columnas) {}

  public record GuardarVista(String nombre, List<String> columnas) {}

  private final CoactivaInformeVistaRepository vistas;
  private final AuthorizationService authorization;

  public CoactivaInformeVistaService(CoactivaInformeVistaRepository vistas, AuthorizationService authorization) {
    this.vistas = vistas;
    this.authorization = authorization;
  }

  @Transactional(readOnly = true)
  public List<VistaItem> mias() {
    authorization.requirePermission(CoactivaPermisos.LEER);
    AuthPrincipal yo = AuthContext.require();
    return vistas.findByTenantIdAndUserIdOrderByNombreAsc(yo.tenantId(), yo.userId()).stream().map(this::item).toList();
  }

  /** Crea la vista o, si ya hay una con ese nombre, le cambia las columnas. */
  @Transactional
  public VistaItem guardar(GuardarVista pedido) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    AuthPrincipal yo = AuthContext.require();
    String nombre = pedido.nombre() == null ? "" : pedido.nombre().trim();
    if (nombre.isEmpty() || nombre.length() > 60) {
      throw ApiException.badRequest("El nombre de la vista debe tener entre 1 y 60 caracteres.");
    }
    List<String> claves =
        CoactivaInformeColumnas.elegir(pedido.columnas() == null ? List.of() : pedido.columnas()).stream()
            .map(CoactivaInformeColumnas.Columna::clave)
            .toList();
    CoactivaInformeVista vista =
        vistas
            .findByTenantIdAndUserIdAndNombre(yo.tenantId(), yo.userId(), nombre)
            .map(
                existente -> {
                  existente.cambiarColumnas(claves);
                  return existente;
                })
            .orElseGet(
                () -> {
                  if (vistas.findByTenantIdAndUserIdOrderByNombreAsc(yo.tenantId(), yo.userId()).size() >= MAX_VISTAS) {
                    throw ApiException.badRequest("Ya tienes " + MAX_VISTAS + " vistas guardadas. Borra alguna.");
                  }
                  return CoactivaInformeVista.create(yo.tenantId(), yo.userId(), nombre, claves);
                });
    return item(vistas.save(vista));
  }

  @Transactional
  public void borrar(UUID id) {
    authorization.requirePermission(CoactivaPermisos.LEER);
    AuthPrincipal yo = AuthContext.require();
    CoactivaInformeVista vista =
        vistas
            .findByIdAndTenantIdAndUserId(id, yo.tenantId(), yo.userId())
            .orElseThrow(() -> ApiException.notFound("Vista no encontrada."));
    vistas.delete(vista);
  }

  private VistaItem item(CoactivaInformeVista v) {
    return new VistaItem(v.getId(), v.getNombre(), v.getColumnas());
  }
}
