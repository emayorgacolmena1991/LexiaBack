package com.lexia.api.modules.notary.municipal;

import com.lexia.api.modules.expedientes.documentos.CaseDocumentoStore;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MunicipalTicketFirmAttachmentService {

  private static final Logger LOG = LoggerFactory.getLogger(MunicipalTicketFirmAttachmentService.class);

  private final CaseDocumentoStore caseDocuments;

  public MunicipalTicketFirmAttachmentService(CaseDocumentoStore caseDocuments) {
    this.caseDocuments = caseDocuments;
  }

  @Transactional
  public UUID adjuntarSiFalta(MunicipalTicketTrack track, String fileName, byte[] pdf) {
    if (track.getFirmLegalDocumentId() != null) {
      return track.getFirmLegalDocumentId();
    }
    String obs =
        track.getPortalSolicitud() == null
            ? "Descargado del portal municipal"
            : "Solicitud municipal " + track.getPortalSolicitud();
    UUID docId =
        caseDocuments.adjuntarIntegracion(
            track.getFirmTenantId(),
            track.getFirmLegalCaseId(),
            track.getEmitidoPorUserId(),
            fileName,
            "application/pdf",
            pdf,
            obs);
    track.setFirmLegalDocumentId(docId);
    LOG.info(
        "Ticket municipal adjunto al expediente case={} document={}",
        track.getFirmLegalCaseId(),
        docId);
    return docId;
  }
}