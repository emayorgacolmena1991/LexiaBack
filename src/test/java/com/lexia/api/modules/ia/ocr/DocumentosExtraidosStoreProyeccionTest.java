package com.lexia.api.modules.ia.ocr;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.lexia.api.modules.ia.llm.ProcesarExpedienteCompletoPayload.DocumentoExtraido;
import com.lexia.api.modules.ia.ocr.DocumentosExtraidosStore.DocumentoExtraidoDTO;
import com.lexia.api.modules.ia.ocr.OcrExpedienteTexto.DocOcr;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DocumentosExtraidosStoreProyeccionTest {

  private final DocumentosExtraidosStore store = new DocumentosExtraidosStore(null);
  private final List<DocOcr> cabeceras =
      List.of(new DocOcr("h1", "CEDULA", "cedula.pdf", "texto"), new DocOcr("h2", "PODER", "poder.pdf", "texto"));

  @Test
  void idQueLaIaNoDevuelveNoTomaLaCabeceraDeOtroPdf() {
    List<DocumentoExtraidoDTO> out =
        store.proyectar(
            List.of(new DocumentoExtraido("no-existe", "CEDULA", null, Map.of())), cabeceras);

    assertNull(out.get(0).nombre());
  }

  @Test
  void sinIdUsaLaCabeceraDeSuPosicion() {
    List<DocumentoExtraidoDTO> out =
        store.proyectar(List.of(new DocumentoExtraido(null, "CEDULA", null, Map.of())), cabeceras);

    assertEquals("cedula.pdf", out.get(0).nombre());
  }

  @Test
  void idConocidoUsaSuPropiaCabecera() {
    List<DocumentoExtraidoDTO> out =
        store.proyectar(
            List.of(new DocumentoExtraido("h2", "PODER", null, Map.of())), cabeceras);

    assertEquals("poder.pdf", out.get(0).nombre());
  }
}
