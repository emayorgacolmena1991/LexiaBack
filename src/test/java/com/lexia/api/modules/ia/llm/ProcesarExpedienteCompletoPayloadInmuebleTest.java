package com.lexia.api.modules.ia.llm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DatosExtraidos;
import org.junit.jupiter.api.Test;

/** El LLM puede devolver los canónicos como {valor, fuenteDocumentoId} o como texto plano. */
class ProcesarExpedienteCompletoPayloadInmuebleTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void campoCanonicoConFuenteSeLee() throws Exception {
    DatosExtraidos datos =
        mapper.readValue(
            "{\"inmueble\":{\"claveCatastral\":\"16-1\",\"canton\":{\"valor\":\"GUAYAQUIL\","
                + "\"fuenteDocumentoId\":\"3d3e\"}}}",
            DatosExtraidos.class);

    assertEquals("16-1", datos.inmueble().claveCatastral());
    assertEquals("GUAYAQUIL", datos.inmueble().canton().valor());
    assertEquals("3d3e", datos.inmueble().canton().fuenteDocumentoId());
    assertNull(datos.inmueble().linderoNorte());
  }

  @Test
  void campoCanonicoComoTextoPlanoNoRompeElParseo() throws Exception {
    DatosExtraidos datos =
        mapper.readValue(
            "{\"inmueble\":{\"linderoNorte\":\"Solar 19\",\"superficieM2\":{\"valor\":\"120\"}}}",
            DatosExtraidos.class);

    assertEquals("Solar 19", datos.inmueble().linderoNorte().valor());
    assertNull(datos.inmueble().linderoNorte().fuenteDocumentoId());
    assertEquals("120", datos.inmueble().superficieM2().valor());
  }

  @Test
  void formatoAnteriorSinCanonicosSigueFuncionando() throws Exception {
    DatosExtraidos datos =
        mapper.readValue(
            "{\"inmueble\":{\"claveCatastral\":\"16-1\",\"avaluo\":61800.89}}", DatosExtraidos.class);

    assertEquals(61800.89, datos.inmueble().avaluo());
    assertNull(datos.inmueble().canton());
  }
}
