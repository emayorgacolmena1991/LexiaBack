-- Última ronda del cotejo (idempotente). Solo textos y decide; no activa reglas.
-- R05: aclara que compara solo los documentos presentes.
-- R18: pasa a MIXTA; el control de construcción lo hace Java (ControlesCotejoJava).

UPDATE app.regla_cotejo SET texto = 'Linderos, área y ubicación del inmueble iguales entre escritura antecedente, historia de dominio, ficha catastral e informe de avalúo. Observa solo diferencias de fondo: medidas, colindantes, área o ubicación distintas. No observes diferencias de redacción, orden, abreviaturas ni unidades equivalentes. El sistema compara clave catastral y avalúo. Compara solo los documentos presentes; si alguno no está en el expediente, no lo pidas.' WHERE codigo = 'R05';

UPDATE app.regla_cotejo SET decide = 'MIXTA', texto = 'Producto de vivienda: indica en datosClave tipoInmueble (CASA, DEPARTAMENTO, LOTE u OTRO) y areaConstruccion (número) según lo que diga cada documento; no observes la construcción. El sistema verifica que haya construcción.' WHERE codigo = 'R18';
