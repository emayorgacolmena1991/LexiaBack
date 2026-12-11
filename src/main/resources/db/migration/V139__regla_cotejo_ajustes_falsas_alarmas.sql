-- Afinado de reglas por falsas alarmas (idempotente). Solo textos y productos; no activa reglas.
-- R03, R04, R05: textos sin observaciones por redacción, formato o datos de la notaría.
-- R13, R16, R17: aclaran cuándo aplican (hipoteca inscrita, estado civil, titulares actuales).
-- R18: incluye TERRENO_Y_VIVIENDA y solo observa lote o área de construcción 0.

UPDATE app.regla_cotejo SET texto = 'El vendedor, o el deudor en sustitución, es el último titular inscrito en la historia de dominio, y la escritura antecedente es el título inscrito que lo acredita. Observa solo si el titular inscrito es otra persona o si el título no consta inscrito. No observes por datos de la notaría ni por el formato de las fechas.' WHERE codigo = 'R03';

UPDATE app.regla_cotejo SET texto = 'Nombres completos y número de identificación de cada compareciente iguales en cédula, papeleta, historia de dominio y escritura antecedente. Observa solo diferencias de fondo: otra persona, un nombre o apellido distinto o faltante, o un dígito distinto. No observes tildes, mayúsculas, abreviaturas ni el orden de nombres y apellidos. El sistema verifica el dígito verificador.' WHERE codigo = 'R04';

UPDATE app.regla_cotejo SET texto = 'Linderos, área y ubicación del inmueble iguales entre escritura antecedente, historia de dominio, ficha catastral e informe de avalúo. Observa solo diferencias de fondo: medidas, colindantes, área o ubicación distintas. No observes diferencias de redacción, orden, abreviaturas ni unidades equivalentes. El sistema compara clave catastral y avalúo.' WHERE codigo = 'R05';

UPDATE app.regla_cotejo SET texto = 'Vivienda hipotecada: si la historia de dominio muestra una hipoteca inscrita a favor de una entidad financiera supervisada (no de una persona natural), debe haber liquidación del saldo emitida por ese acreedor y minuta de levantamiento firmada por su representante, con nombramiento o poder especial y RUC. Si no consta hipoteca inscrita, esta regla no aplica. El acreedor y la hipoteca coinciden con los inscritos en la historia de dominio.' WHERE codigo = 'R13';

UPDATE app.regla_cotejo SET texto = 'Modalidad solidaria: cada deudor solidario (puede ser el cónyuge o conviviente) comparece con cédula, papeleta y estado civil. Observa solo si falta alguno de esos documentos, o si la cédula o los documentos indican que es casado o vive en unión de hecho, caso en que se aplica R07.' WHERE codigo = 'R16';

UPDATE app.regla_cotejo SET texto = 'Si los documentos muestran que vendedor y comprador actuales son padres e hijos (partidas de nacimiento u otra prueba expresa; no lo deduzcas solo por los apellidos), indica que antes de la escritura se requiere el pago en el SRI del impuesto a la donación presunta. Compara solo al vendedor y comprador actuales, no a titulares anteriores.' WHERE codigo = 'R17';

UPDATE app.regla_cotejo SET texto = 'Producto de vivienda: observa SOLO si algún documento describe expresamente el inmueble como lote, solar o terreno sin construcción, o si la ficha catastral o el avalúo indican área de construcción 0. Si los documentos no mencionan la construcción, no observes. TERRENO_Y_VIVIENDA es una vivienda terminada con su terreno y también exige construcción.' WHERE codigo = 'R18';

UPDATE app.regla_cotejo SET productos = array_append(productos, 'TERRENO_Y_VIVIENDA')
WHERE codigo = 'R18' AND NOT ('TERRENO_Y_VIVIENDA' = ANY(productos));
