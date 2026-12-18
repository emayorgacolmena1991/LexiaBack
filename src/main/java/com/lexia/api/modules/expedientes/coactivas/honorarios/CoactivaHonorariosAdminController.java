package com.lexia.api.modules.expedientes.coactivas.honorarios;

import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaHonorariosDtos.HonorariosItem;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaHonorariosDtos.HonorariosRequest;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/coactivas/honorarios")
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaHonorariosAdminController {

  private final CoactivaHonorariosService service;

  public CoactivaHonorariosAdminController(CoactivaHonorariosService service) {
    this.service = service;
  }

  @GetMapping
  public HonorariosItem vigente() {
    return service.vigente();
  }

  @PutMapping
  public HonorariosItem guardar(@Valid @RequestBody HonorariosRequest request) {
    return service.guardar(request);
  }
}
