package com.lexia.api.modules.expedientes.coactivas.ia;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import org.junit.jupiter.api.Test;

class CoactivaDiagnosticoNumeroOficioTest {

  private final CoactivaDiagnosticoParser parser = new CoactivaDiagnosticoParser(new ObjectMapper());

  @Test
  void leeElNumeroDelOficioDetectadoPorLaIa() {
    String raw =
        "{\"documentos_identificados\":["
            + "{\"tipo\":\"OFICIO_RETENCION_SB_SEPS\",\"foja_inicio\":61,\"foja_fin\":65,\"presente\":true,"
            + "\"numero_oficio\":\"0001-2026-ABCD-SB-ENTIDAD X\"},"
            + "{\"tipo\":\"OFICIO_REGISTRO_PROPIEDAD\",\"foja_inicio\":77,\"foja_fin\":77,\"presente\":true,\"numero_oficio\":null}]}";

    List<CoactivaDiagnostico.Documento> docs = parser.parse(raw).diagnostico().documentos();

    assertEquals("0001-2026-ABCD-SB-ENTIDAD X", docs.get(0).numero());
    assertNull(docs.get(1).numero());
  }
}
