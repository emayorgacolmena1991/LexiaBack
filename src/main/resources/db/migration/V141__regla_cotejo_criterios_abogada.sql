-- Criterios de la abogada del estudio (idempotente):
-- - regla_cotejo: el código admite R01–R20.
-- - R19 (comunidad hereditaria) y R20 (avalúo con área y valor de construcción): nuevas, inactivas,
--   en todos los tenants (incluido el maestro). No activan ninguna regla.

ALTER TABLE app.regla_cotejo DROP CONSTRAINT IF EXISTS ck_regla_cotejo_codigo;
ALTER TABLE app.regla_cotejo
    ADD CONSTRAINT ck_regla_cotejo_codigo CHECK (codigo ~ '^R(0[1-9]|1[0-9]|20)$');

INSERT INTO app.regla_cotejo (tenant_id, codigo, texto, productos, condiciones, severidad_base, canton, decide, fuente_url, fecha_consulta, activa)
SELECT t.id, 'R19',
       'Si el vendedor adquirió por herencia o compró derechos y acciones dentro de una comunidad hereditaria, esa adquisición no basta para hipotecar: exige la escritura de terminación o partición de la comunidad hereditaria inscrita.',
       ARRAY['VIV_TERMINADA_IND','VIV_TERMINADA_PREF','VIV_TERMINADA_SOLID','VIV_TERMINADA_COMPANIA','VIV_HIPOTECADA_BIESS','SUSTITUCION_HIPOTECA']::TEXT[],
       NULL::TEXT[], 'HIGH', NULL, 'IA',
       'criterio de la abogada del estudio',
       DATE '2026-12-10', FALSE
FROM control.tenant t
ON CONFLICT (tenant_id, codigo) DO NOTHING;

INSERT INTO app.regla_cotejo (tenant_id, codigo, texto, productos, condiciones, severidad_base, canton, decide, fuente_url, fecha_consulta, activa)
SELECT t.id, 'R20',
       'El avalúo debe indicar el área y el valor de la construcción; si no los indica, observa que debe completarse.',
       ARRAY['VIV_TERMINADA_IND','VIV_TERMINADA_PREF','VIV_TERMINADA_SOLID','VIV_TERMINADA_COMPANIA','VIV_HIPOTECADA_BIESS','SUSTITUCION_HIPOTECA']::TEXT[],
       NULL::TEXT[], 'MEDIUM', NULL, 'IA',
       'criterio de la abogada del estudio',
       DATE '2026-12-10', FALSE
FROM control.tenant t
ON CONFLICT (tenant_id, codigo) DO NOTHING;
