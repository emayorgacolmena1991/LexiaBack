package com.lexia.api.modules.expedientes.coactivas.oficios;

import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Oficios detectados por la IA en el expediente y su registro opcional (origen IA). */
@RestController
@RequestMapping("/api/v1/coactivas/expedientes/{expedienteId}/oficios-detectados")
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaOficioDetectadoController {

  private final CoactivaOficioDetectadoService service;

  public CoactivaOficioDetectadoController(CoactivaOficioDetectadoService service) {
    this.service = service;
  }

  @GetMapping
  public List<CoactivaOficioDetectadoService.Detectado> listar(@PathVariable UUID expedienteId) {
    return service.listar(expedienteId);
  }

  @PostMapping("/registrar")
  public CoactivaOficioDetectadoService.Registrado registrar(
      @PathVariable UUID expedienteId, @RequestBody CoactivaOficioDetectadoService.Registro body) {
    return service.registrar(expedienteId, body);
  }
}
