package com.lexia.api.modules.expedientes.coactivas.expediente;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/coactivas/expedientes/{expedienteId}/checklist")
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaChecklistController {

  public record ValidarIaRequest(@NotNull @Size(max = 8) List<String> codigos) {}

  private final CoactivaChecklistService service;

  public CoactivaChecklistController(CoactivaChecklistService service) {
    this.service = service;
  }

  @GetMapping
  public CoactivaChecklistService.Estado estado(@PathVariable UUID expedienteId) {
    return service.estado(expedienteId);
  }

  @PostMapping("/validar-ia")
  public CoactivaChecklistService.Estado validarIa(
      @PathVariable UUID expedienteId, @RequestBody ValidarIaRequest request) {
    return service.validarIa(expedienteId, request.codigos());
  }

  @PostMapping("/{codigo}/validar")
  public CoactivaChecklistService.Estado validarManual(
      @PathVariable UUID expedienteId, @PathVariable String codigo) {
    return service.validarManual(expedienteId, codigo);
  }
}
