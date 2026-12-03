package com.lexia.api.modules.expedientes.coactivas.reportes;

import com.lexia.api.modules.expedientes.coactivas.CoactivaEtapa;

/**
 * Nombre de la etapa tal como lo escribe Banecuador en su informe mensual. Las etapas internas
 * de Lexia que el banco no usa (previa, RPV, escrito, honorarios, archivo) salen con su nombre.
 */
final class CoactivaMatrizEtapas {

  private CoactivaMatrizEtapas() {}

  static String banco(String etapa) {
    return CoactivaEtapa.parse(etapa).map(CoactivaMatrizEtapas::banco).orElse(null);
  }

  static String banco(CoactivaEtapa etapa) {
    return switch (etapa) {
      case OPI_EMITIDA -> "ORDEN DE PAGO INMEDIATO (COA)";
      case NOTIFICACION_COA -> "NOTIFICACIÓN (COA)";
      case MEDIDAS_CAUTELARES -> "MEDIDAS CAUTELARES";
      case EMBARGO -> "EMBARGO";
      case AVALUO -> "AVALÚO";
      case REMATE -> "PRIMER SEÑALAMIENTO";
      case CONVENIO -> "CONVENIO DE PAGO";
      default -> etapa.label().toUpperCase(java.util.Locale.ROOT);
    };
  }
}
