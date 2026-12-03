package com.lexia.api.modules.expedientes.comparecientes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.expedientes.comparecientes.RolCompareciente.Parte;
import com.lexia.api.modules.expedientes.documentos.CargaDocumentoDtos.DocumentoOcrResultadoDTO;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LigarPorCedulaTest {

  private static Compareciente persona(String cedula) {
    Compareciente c = Compareciente.nuevo(UUID.randomUUID(), UUID.randomUUID(), Compareciente.ORIGEN_IA, null);
    c.asignar(Parte.COMPRADORA, RolCompareciente.COMPRADOR, 0, "X", cedula, null, null, null, null, false, false);
    return c;
  }

  private static DocumentoOcrResultadoDTO doc(String id, String tipo, String texto) {
    return new DocumentoOcrResultadoDTO(id, id + ".pdf", tipo, texto, null, "LEGIBLE", null, 100);
  }

  @Test
  void ligaLaCedulaYLaPapeletaAlCompareciente() {
    Compareciente comprador = persona("0926118472");
    Compareciente vendedor = persona("0917345282");
    List<DocumentoOcrResultadoDTO> docs =
        List.of(
            doc("D1", "CEDULA", "CEDULA No. 0926118472 PEÑAFIEL"),
            doc("D2", "PAPELETA", "Papeleta: 0917345282 CASTRO"),
            doc("D3", "AVALUO", "Cédula 0926118472"));

    Map<String, UUID> out =
        ComparecientesService.ligarPorCedula(List.of(comprador, vendedor), docs, Map.of());

    assertEquals(Map.of("D1", comprador.getId(), "D2", vendedor.getId()), out);
  }

  @Test
  void noLigaSiLaCedulaEsAmbiguaOSiYaEstaLigado() {
    Compareciente a = persona("0926118472");
    Compareciente b = persona("0926118472");
    List<DocumentoOcrResultadoDTO> docs = List.of(doc("D1", "CEDULA", "0926118472"));

    assertTrue(ComparecientesService.ligarPorCedula(List.of(a, b), docs, Map.of()).isEmpty());
    assertTrue(
        ComparecientesService.ligarPorCedula(List.of(a), docs, Map.of("D1", a.getId())).isEmpty());
  }
}
