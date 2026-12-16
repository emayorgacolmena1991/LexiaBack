package com.lexia.api.modules.notary.municipal.portal;

public record MunicipalPortalRow(
    String tramite, String solicitud, String tipo, String estado, boolean verTicketDisponible) {}