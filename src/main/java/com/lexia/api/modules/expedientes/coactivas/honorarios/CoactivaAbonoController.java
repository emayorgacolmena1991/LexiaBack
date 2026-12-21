package com.lexia.api.modules.expedientes.coactivas.honorarios;

import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoDtos.AbonoItem;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoDtos.AbonoRequest;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoDtos.AbonosResponse;
import com.lexia.api.modules.expedientes.coactivas.honorarios.CoactivaAbonoDtos.AnexoItem;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/coactivas/expedientes/{id}/abonos")
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class CoactivaAbonoController {

  private final CoactivaAbonoService service;

  public CoactivaAbonoController(CoactivaAbonoService service) {
    this.service = service;
  }

  @GetMapping
  public AbonosResponse listar(@PathVariable UUID id) {
    return service.listar(id);
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public AbonoItem registrar(@PathVariable UUID id, @Valid @RequestBody AbonoRequest request) {
    return service.registrar(id, request);
  }

  @GetMapping("/{abonoId}/anexos")
  public List<AnexoItem> listarAnexos(@PathVariable UUID id, @PathVariable UUID abonoId) {
    return service.listarAnexos(id, abonoId);
  }

  @PostMapping(value = "/{abonoId}/anexos", consumes = "multipart/form-data")
  @ResponseStatus(HttpStatus.CREATED)
  public AnexoItem subirAnexo(
      @PathVariable UUID id,
      @PathVariable UUID abonoId,
      @RequestParam("archivo") MultipartFile archivo) {
    return service.subirAnexo(id, abonoId, archivo);
  }

  @DeleteMapping("/{abonoId}/anexos/{anexoId}")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void quitarAnexo(
      @PathVariable UUID id, @PathVariable UUID abonoId, @PathVariable UUID anexoId) {
    service.quitarAnexo(id, abonoId, anexoId);
  }
}
