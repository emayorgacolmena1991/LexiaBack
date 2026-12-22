package com.lexia.api.modules.expedientes.coactivas.ia;

import com.lexia.api.modules.expedientes.coactivas.CoactivaTexto;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaExpedienteService;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipante;
import com.lexia.api.modules.expedientes.coactivas.expediente.CoactivaParticipanteRepository;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Da de alta en el expediente las personas que la IA lee en el análisis y que aún no existen:
 * codeudores, garantes solidarios y el segundo deudor principal.
 */
public final class CoactivaPersonasSincronizador {

  private final CoactivaParticipanteRepository participantes;

  public CoactivaPersonasSincronizador(CoactivaParticipanteRepository participantes) {
    this.participantes = participantes;
  }

  /** Devuelve cuántas personas se agregaron. */
  public int sincronizar(UUID tenantId, UUID expedienteId, Map<String, Object> datos) {
    if (datos == null) {
      return 0;
    }
    // El deudor 1 se da de alta al recibir el expediente; aquí solo se agrega el deudor 2.
    return rol(tenantId, expedienteId, datos, CoactivaParticipante.DEUDOR, "deudor_principal", 2, 2)
        + rol(tenantId, expedienteId, datos, CoactivaParticipante.CODEUDOR, "codeudor", 1, 2)
        + rol(tenantId, expedienteId, datos, CoactivaParticipante.GARANTE, "garante_solidario", 1, 2);
  }

  private int rol(
      UUID tenantId,
      UUID expedienteId,
      Map<String, Object> datos,
      String rol,
      String clave,
      int desde,
      int hasta) {
    int creados = 0;
    for (int i = desde; i <= hasta; i++) {
      Object valor = datos.get("nombre_" + clave + "_" + i);
      String nombre = valor == null ? null : CoactivaTexto.sanitizarDeudor(valor.toString());
      if (nombre == null || nombre.isBlank()) {
        continue;
      }
      Object cedula = datos.get("cedula_" + clave + "_" + i);
      String identificacion = cedula == null ? null : CoactivaTexto.normalizarIdentificacion(cedula.toString());
      int orden = i;
      List<CoactivaParticipante> actuales =
          participantes.findByTenantIdAndExpedienteIdAndDeletedAtIsNullOrderByOrdenAsc(tenantId, expedienteId);
      if (actuales.stream().anyMatch(p -> rol.equals(p.getRol()) && p.getOrden() == orden)) {
        continue;
      }
      // Una persona ya registrada, con cualquier rol, no se duplica.
      if (yaExiste(actuales, nombre, identificacion)) {
        continue;
      }
      CoactivaParticipante persona = CoactivaParticipante.create(tenantId, expedienteId, rol, i, nombre, "IA");
      if (identificacion != null) {
        persona.setIdentificacion(identificacion, CoactivaExpedienteService.tipoIdentificacionDe(identificacion));
      }
      participantes.save(persona);
      creados++;
    }
    return creados;
  }

  private static boolean yaExiste(List<CoactivaParticipante> actuales, String nombre, String identificacion) {
    String buscado = CoactivaParejasPersona.normalizar(nombre);
    return actuales.stream()
        .anyMatch(
            p ->
                (identificacion != null && identificacion.equals(p.getIdentificacion()))
                    || buscado.equals(CoactivaParejasPersona.normalizar(p.getNombreCompleto())));
  }
}
