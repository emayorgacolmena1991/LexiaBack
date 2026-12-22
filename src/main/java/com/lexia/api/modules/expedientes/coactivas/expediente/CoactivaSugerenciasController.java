package com.lexia.api.modules.expedientes.coactivas.expediente;

import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/coactivas/expedientes/{expedienteId}")
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaSugerenciasController {

  public record ConfirmarRequest(UUID delegadoId) {}

  private final CoactivaSugerenciasService service;

  public CoactivaSugerenciasController(CoactivaSugerenciasService service) {
    this.service = service;
  }

  @GetMapping("/sugerencias")
  public CoactivaSugerenciasService.Sugerencias sugerencias(@PathVariable UUID expedienteId) {
    return service.sugerencias(expedienteId);
  }

  @PostMapping("/sugerencias/{campo}/confirmar")
  public CoactivaSugerenciasService.Sugerencias confirmar(
      @PathVariable UUID expedienteId,
      @PathVariable String campo,
      @RequestBody(required = false) ConfirmarRequest request) {
    return service.confirmar(expedienteId, campo, request == null ? null : request.delegadoId());
  }

  /** Agrega los intervinientes del último análisis de IA que aún no están en el expediente. */
  @PostMapping("/sincronizar-personas")
  public CoactivaSugerenciasService.PersonasSincronizadas sincronizarPersonas(@PathVariable UUID expedienteId) {
    return service.sincronizarPersonas(expedienteId);
  }
}
