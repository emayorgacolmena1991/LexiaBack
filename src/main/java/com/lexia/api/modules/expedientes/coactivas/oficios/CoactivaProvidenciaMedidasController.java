package com.lexia.api.modules.expedientes.coactivas.oficios;

import java.time.LocalDate;
import java.util.Collections;
import java.util.Map;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Fecha de la providencia de medidas, tomada de Actuación. Solo sugerencia: la abogada la confirma. */
@RestController
@RequestMapping("/api/v1/coactivas/expedientes/{expedienteId}/fecha-providencia-medidas")
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaProvidenciaMedidasController {

  private final CoactivaOficioDetectadoService service;

  public CoactivaProvidenciaMedidasController(CoactivaOficioDetectadoService service) {
    this.service = service;
  }

  @GetMapping
  public Map<String, LocalDate> fecha(@PathVariable UUID expedienteId) {
    return Collections.singletonMap("fecha", service.fechaProvidenciaMedidas(expedienteId).orElse(null));
  }
}
