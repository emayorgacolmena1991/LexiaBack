package com.lexia.api.modules.notary.municipal;

public enum MunicipalTicketTrackEstado {
  PENDIENTE,
  ESPERANDO_VENTANA,
  SIN_CATASTRO,
  EN_PORTAL_SIN_TICKET,
  TICKET_LISTO,
  ADJUNTO,
  NOTIFICADO,
  NO_ENCONTRADO,
  ERROR;

  public static MunicipalTicketTrackEstado fromDb(String raw) {
    return MunicipalTicketTrackEstado.valueOf(raw.trim().toUpperCase());
  }
}