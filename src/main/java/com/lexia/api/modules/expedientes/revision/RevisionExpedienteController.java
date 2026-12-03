package com.lexia.api.modules.expedientes.revision;

import com.lexia.api.modules.expedientes.PermisoExpediente;
import com.lexia.api.modules.identity.AuthorizationService;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/expedientes/{expedienteId}")
public class RevisionExpedienteController {

  private final ObjectProvider<AuthorizationService> authorization;
  private final HallazgoResolucionService hallazgos;
  private final SolicitudDocumentoService solicitudes;

  public RevisionExpedienteController(
      ObjectProvider<AuthorizationService> authorization,
      HallazgoResolucionService hallazgos,
      SolicitudDocumentoService solicitudes) {
    this.authorization = authorization;
    this.hallazgos = hallazgos;
    this.solicitudes = solicitudes;
  }

  @GetMapping("/hallazgos/resueltos")
  public List<HallazgoResolucionService.Resolucion> resueltos(@PathVariable UUID expedienteId) {
    PermisoExpediente.leer(authorization);
    return hallazgos.listar(expedienteId);
  }

  public record ResolverHallazgoRequest(String nota) {}

  @PutMapping("/hallazgos/{clave}/resolucion")
  public HallazgoResolucionService.Resolucion resolver(
      @PathVariable UUID expedienteId,
      @PathVariable String clave,
      @RequestBody ResolverHallazgoRequest request) {
    PermisoExpediente.escribir(authorization);
    return hallazgos.resolver(expedienteId, clave, request == null ? null : request.nota());
  }

  public record SolicitudDocumentoRequest(String codigoTipo, String nota) {}

  @PostMapping("/solicitudes-documento")
  public void solicitarDocumento(
      @PathVariable UUID expedienteId, @RequestBody SolicitudDocumentoRequest request) {
    PermisoExpediente.escribir(authorization);
    solicitudes.solicitar(
        expedienteId, request == null ? null : request.codigoTipo(), request == null ? null : request.nota());
  }
}
