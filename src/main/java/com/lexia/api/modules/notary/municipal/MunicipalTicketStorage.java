package com.lexia.api.modules.notary.municipal;

import com.lexia.api.common.storage.ArchivoStorage;
import java.io.ByteArrayInputStream;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class MunicipalTicketStorage {

  private final ArchivoStorage archivos;

  public MunicipalTicketStorage(ArchivoStorage archivos) {
    this.archivos = archivos;
  }

  public String guardarPdf(UUID notaryTenantId, UUID remisionId, String fileName, byte[] pdf) {
    String clave =
        notaryTenantId
            + "/notaria/municipal-tickets/"
            + remisionId
            + "/"
            + UUID.randomUUID()
            + "_"
            + safeName(fileName);
    archivos.guardar(clave, new ByteArrayInputStream(pdf), pdf.length, "application/pdf");
    return clave;
  }

  public byte[] leer(String storageKey) {
    return archivos.leer(storageKey);
  }

  private static String safeName(String name) {
    if (name == null || name.isBlank()) {
      return "ticket.pdf";
    }
    return name.replaceAll("[^a-zA-Z0-9._-]", "_");
  }
}