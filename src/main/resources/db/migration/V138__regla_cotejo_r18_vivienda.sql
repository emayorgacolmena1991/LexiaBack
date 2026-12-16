-- Ajustes por respuestas de la abogada (idempotente):
-- - regla_cotejo: el código admite R01–R18.
-- - R15 (vivienda preferencial): texto, severidad HIGH y fecha de consulta. fuente_url no cambia.
-- - R18 (producto de vivienda con construcción): nueva, inactiva, en todos los tenants (incluido el
--   maestro). TERRENO_Y_VIVIENDA queda fuera hasta que se confirme qué representa.
-- - document_requirement: CERT_NO_POSEER_BIENES esencial en VIV_TERMINADA_PREF y en CREDITO_PREFERENCIAL.
-- No activa ninguna regla.

ALTER TABLE app.regla_cotejo DROP CONSTRAINT IF EXISTS ck_regla_cotejo_codigo;
ALTER TABLE app.regla_cotejo
    ADD CONSTRAINT ck_regla_cotejo_codigo CHECK (codigo ~ '^R(0[1-9]|1[0-8])$');

UPDATE app.regla_cotejo
SET texto = 'Vivienda preferencial: el documento esencial es el certificado de no poseer bienes emitido por el Registro de la Propiedad; si falta, obsérvalo como faltante (CERT_NO_POSEER_BIENES). Si el certificado indica que el comprador posee bienes, el dictamen es REJECTED. La vivienda debe tener más de un dormitorio. El sistema verifica avalúo ≤ 228,42 SBU.',
    severidad_base = 'HIGH',
    fecha_consulta = DATE '2026-12-09'
WHERE codigo = 'R15';

INSERT INTO app.regla_cotejo (tenant_id, codigo, texto, productos, condiciones, severidad_base, canton, decide, fuente_url, fecha_consulta, activa)
SELECT t.id, 'R18',
       'Producto de vivienda: el inmueble debe tener una construcción (casa, departamento o edificación) que conste en la historia de dominio, la escritura antecedente, la ficha catastral o el avalúo. Si solo consta un lote o solar sin construcción, observa que el producto no corresponde y que el trámite sería de terreno.',
       ARRAY['VIV_TERMINADA_IND','VIV_TERMINADA_PREF','VIV_TERMINADA_SOLID','VIV_TERMINADA_COMPANIA','VIV_HIPOTECADA_BIESS','SUSTITUCION_HIPOTECA']::TEXT[],
       NULL::TEXT[], 'HIGH', NULL, 'IA',
       'https://www.biess.fin.ec/files/documentos-de-descarga/prestamo-hipotecario/Anexo%20-%20Adquisici%C3%B3n%20de%20Vivienda%20y%20Sustituci%C3%B3n%20de%20Hipoteca.pdf',
       DATE '2026-12-09', FALSE
FROM control.tenant t
ON CONFLICT (tenant_id, codigo) DO NOTHING;

UPDATE app.document_requirement
SET esencial = TRUE
WHERE document_type_code = 'CERT_NO_POSEER_BIENES'
  AND esencial IS DISTINCT FROM TRUE
  AND ((product_code = 'VIV_TERMINADA_PREF' AND condicion IS NULL)
       OR condicion = 'CREDITO_PREFERENCIAL');
