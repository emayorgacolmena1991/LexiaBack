package com.lexia.api.modules.ia.llm;

import java.util.Collection;
import java.util.List;

/**
 * Doble en memoria de ReglasCotejoService para la evaluación (CotejoEvalTest): R01–R20 activas, sin
 * tocar la BD. Generado desde el seed de V137 y los ajustes de V138, V139, V140 y V141 (regla_cotejo): si cambia el seed, regenerar. Aplica
 * la misma regla que la consulta: productos contiene el producto O condiciones tiene una condición
 * confirmada O ambos vacíos (todos los casos). Todas las reglas del seed tienen canton NULL.
 */
final class ReglasCotejoDobleEval {

  record Fila(String codigo, String decide, List<String> productos, List<String> condiciones,
      String severidad, String texto) {}

  static final List<Fila> REGLAS =
      List.of(
      new Fila("R01", "JAVA", List.of("VIV_HIPOTECADA_BIESS", "VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID", "VIV_TERMINADA_COMPANIA", "SUSTITUCION_HIPOTECA", "TERRENO_Y_VIVIENDA"), List.of(), "MEDIUM", "Cada documento con vigencia dentro de max_validity_days del requisito (producto + cantón). Guayaquil: historia de dominio 90 días desde su emisión."),
      new Fila("R02", "JAVA", List.of("VIV_HIPOTECADA_BIESS", "VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID", "VIV_TERMINADA_COMPANIA", "SUSTITUCION_HIPOTECA", "TERRENO_Y_VIVIENDA"), List.of(), "MEDIUM", "Predial y ficha catastral del año en curso; planilla de servicios y certificado de expensas del mes en curso."),
      new Fila("R03", "IA", List.of("VIV_HIPOTECADA_BIESS", "VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID", "VIV_TERMINADA_COMPANIA", "SUSTITUCION_HIPOTECA", "TERRENO_Y_VIVIENDA"), List.of(), "HIGH", "El vendedor, o el deudor en sustitución, es el último titular inscrito en la historia de dominio, y la escritura antecedente es el título inscrito que lo acredita. Observa solo si el titular inscrito es otra persona o si el título no consta inscrito. No observes por datos de la notaría ni por el formato de las fechas."),
      new Fila("R04", "MIXTA", List.of("VIV_HIPOTECADA_BIESS", "VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID", "VIV_TERMINADA_COMPANIA", "SUSTITUCION_HIPOTECA", "TERRENO_Y_VIVIENDA"), List.of(), "HIGH", "Nombres completos y número de identificación de cada compareciente iguales en cédula, papeleta, historia de dominio y escritura antecedente. Observa solo diferencias de fondo: otra persona, un nombre o apellido distinto o faltante, o un dígito distinto. No observes tildes, mayúsculas, abreviaturas ni el orden de nombres y apellidos. El sistema verifica el dígito verificador."),
      new Fila("R05", "MIXTA", List.of("VIV_HIPOTECADA_BIESS", "VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID", "VIV_TERMINADA_COMPANIA", "SUSTITUCION_HIPOTECA", "TERRENO_Y_VIVIENDA"), List.of(), "HIGH", "Linderos, área y ubicación del inmueble iguales entre escritura antecedente, historia de dominio, ficha catastral e informe de avalúo. Observa solo diferencias de fondo: medidas, colindantes, área o ubicación distintas. No observes diferencias de redacción, orden, abreviaturas ni unidades equivalentes. El sistema compara clave catastral y avalúo. Compara solo los documentos presentes; si alguno no está en el expediente, no lo pidas."),
      new Fila("R06", "IA", List.of("VIV_HIPOTECADA_BIESS", "VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID", "VIV_TERMINADA_COMPANIA", "SUSTITUCION_HIPOTECA", "TERRENO_Y_VIVIENDA"), List.of(), "HIGH", "Revisa en la historia de dominio hipotecas, prohibiciones de enajenar, embargos, demandas y patrimonio familiar. En VIV_TERMINADA_IND, VIV_TERMINADA_PREF, VIV_TERMINADA_SOLID, VIV_TERMINADA_COMPANIA y TERRENO_Y_VIVIENDA el inmueble debe estar libre; si hay hipoteca, exige minuta de levantamiento del acreedor antes de la nueva escritura. En VIV_HIPOTECADA_BIESS y SUSTITUCION_HIPOTECA solo se admite la hipoteca que se cancela con este crédito; cualquier otro gravamen se observa."),
      new Fila("R07", "IA", List.of("VIV_HIPOTECADA_BIESS", "VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID", "VIV_TERMINADA_COMPANIA", "SUSTITUCION_HIPOTECA", "TERRENO_Y_VIVIENDA"), List.of("DISOLUCION_SOCIEDAD_CONYUGAL"), "HIGH", "Si el vendedor o deudor es casado o vive en unión de hecho, el inmueble adquirido durante el vínculo se enajena o grava con la comparecencia de ambos cónyuges o convivientes. La unión de hecho se acredita con el acta inscrita en el Registro Civil. Si hay capitulaciones matrimoniales sobre el inmueble, deben estar inscritas en el Registro de la Propiedad para que solo comparezca el cónyuge propietario. Si la sociedad conyugal está disuelta, exige la partida de matrimonio con la marginación de la disolución."),
      new Fila("R08", "IA", List.of(), List.of("PROPIEDAD_HORIZONTAL"), "HIGH", "Propiedad horizontal: escritura de declaratoria inscrita; parqueaderos, bodegas y áreas complementarias individualizados en ella; certificado de expensas sellado del mes en curso; nombramiento del administrador con acta de asamblea o, si no hay administrador, declaración juramentada."),
      new Fila("R09", "IA", List.of("VIV_TERMINADA_COMPANIA"), List.of("COMPANIA_VENDEDORA"), "HIGH", "Vendedor compañía: RUC, certificado del 1,5 por mil, patente municipal, escritura de constitución, nombramiento del representante legal inscrito y acta de junta que autoriza la venta. Quien comparece es el representante del nombramiento vigente."),
      new Fila("R10", "IA", List.of(), List.of("HEREDEROS"), "HIGH", "Vendedores herederos: posesión efectiva inscrita en el Registro de la Propiedad, formulario 108 del SRI (impuesto a la herencia) de cada heredero, y comparecencia de todos los herederos y del cónyuge o conviviente sobreviviente, o poder de quienes no comparecen."),
      new Fila("R11", "MIXTA", List.of(), List.of("COMPARECE_CON_PODER"), "HIGH", "Quien comparece por otro presenta un poder otorgado ante notario. Si es poder general, debe facultar expresamente a disponer o gravar bienes. Observa si alguien comparece por otro sin poder, ofreciendo ratificación posterior (art. 1492 del Código Civil). El sistema exige razón de vigencia si el poder tiene más de un año."),
      new Fila("R12", "MIXTA", List.of("VIV_HIPOTECADA_BIESS", "VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID", "VIV_TERMINADA_COMPANIA", "SUSTITUCION_HIPOTECA", "TERRENO_Y_VIVIENDA"), List.of(), "HIGH", "El acceso al inmueble es por vía pública; si las escrituras muestran acceso a través de otra propiedad, debe constar una servidumbre de paso inscrita. El sistema verifica la superficie: hasta 5.000 m2 en zona urbana o 10.000 m2 en zona rural."),
      new Fila("R13", "IA", List.of("VIV_HIPOTECADA_BIESS"), List.of(), "HIGH", "Vivienda hipotecada: si la historia de dominio muestra una hipoteca inscrita a favor de una entidad financiera supervisada (no de una persona natural), debe haber liquidación del saldo emitida por ese acreedor y minuta de levantamiento firmada por su representante, con nombramiento o poder especial y RUC. Si no consta hipoteca inscrita, esta regla no aplica. El acreedor y la hipoteca coinciden con los inscritos en la historia de dominio."),
      new Fila("R14", "MIXTA", List.of("SUSTITUCION_HIPOTECA"), List.of(), "HIGH", "Sustitución: liquidación del saldo emitida por la entidad financiera acreedora de la hipoteca inscrita, sin cuotas vencidas ni dividendos en mora; no hay otros gravámenes. El sistema verifica que el avalúo sea al menos el 125 % del saldo."),
      new Fila("R15", "MIXTA", List.of("VIV_TERMINADA_PREF"), List.of(), "HIGH", "Vivienda preferencial: el documento esencial es el certificado de no poseer bienes emitido por el Registro de la Propiedad; si falta, obsérvalo como faltante (CERT_NO_POSEER_BIENES). Si el certificado indica que el comprador posee bienes, el dictamen es REJECTED. La vivienda debe tener más de un dormitorio. El sistema verifica avalúo ≤ 228,42 SBU."),
      new Fila("R16", "IA", List.of("VIV_TERMINADA_SOLID"), List.of(), "MEDIUM", "Modalidad solidaria: cada deudor solidario (puede ser el cónyuge o conviviente) comparece con cédula, papeleta y estado civil. Observa solo si falta alguno de esos documentos, o si la cédula o los documentos indican que es casado o vive en unión de hecho, caso en que se aplica R07."),
      new Fila("R17", "IA", List.of("VIV_HIPOTECADA_BIESS", "VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID", "VIV_TERMINADA_COMPANIA", "SUSTITUCION_HIPOTECA", "TERRENO_Y_VIVIENDA"), List.of(), "LOW", "Si los documentos muestran que vendedor y comprador actuales son padres e hijos (partidas de nacimiento u otra prueba expresa; no lo deduzcas solo por los apellidos), indica que antes de la escritura se requiere el pago en el SRI del impuesto a la donación presunta. Compara solo al vendedor y comprador actuales, no a titulares anteriores."),
      new Fila("R18", "MIXTA", List.of("VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID", "VIV_TERMINADA_COMPANIA", "VIV_HIPOTECADA_BIESS", "SUSTITUCION_HIPOTECA", "TERRENO_Y_VIVIENDA"), List.of(), "HIGH", "Producto de vivienda: indica en datosClave tipoInmueble (CASA, DEPARTAMENTO, LOTE u OTRO) y areaConstruccion (número) según lo que diga cada documento; no observes la construcción. El sistema verifica que haya construcción."),
      new Fila("R19", "IA", List.of("VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID", "VIV_TERMINADA_COMPANIA", "VIV_HIPOTECADA_BIESS", "SUSTITUCION_HIPOTECA", "TERRENO_Y_VIVIENDA"), List.of(), "HIGH", "Si el vendedor adquirió por herencia o compró derechos y acciones dentro de una comunidad hereditaria, esa adquisición no basta para hipotecar: exige la escritura de terminación o partición de la comunidad hereditaria inscrita."),
      new Fila("R20", "IA", List.of("VIV_TERMINADA_IND", "VIV_TERMINADA_PREF", "VIV_TERMINADA_SOLID", "VIV_TERMINADA_COMPANIA", "VIV_HIPOTECADA_BIESS", "SUSTITUCION_HIPOTECA", "TERRENO_Y_VIVIENDA"), List.of(), "MEDIUM", "Si hay informe de avalúo y no indica el área y el valor de la construcción, observa que debe completarse. Si no hay avalúo, es un FALTANTE, no esta regla. No confundas el área de terreno con el área de construcción."));
  private ReglasCotejoDobleEval() {}

  static List<ReglasCotejoService.Regla> aplicables(
      String producto, String decide, Collection<String> condiciones) {
    return REGLAS.stream()
        .filter(f -> f.decide().equals(decide))
        .filter(f -> aplica(f, producto, condiciones))
        .map(f -> new ReglasCotejoService.Regla(f.codigo(), f.texto(), f.severidad()))
        .toList();
  }

  static boolean aplica(Fila f, String producto, Collection<String> condiciones) {
    boolean ambosVacios = f.productos().isEmpty() && f.condiciones().isEmpty();
    return ambosVacios
        || f.productos().contains(producto)
        || f.condiciones().stream().anyMatch(condiciones::contains);
  }
}
