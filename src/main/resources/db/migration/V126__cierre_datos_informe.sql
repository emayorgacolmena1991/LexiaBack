-- Informe legal: datos de cierre editables por el abogado. NULL = usar el valor propuesto (minuta,
-- captura BIESS, comparecientes). Sin backfill: los expedientes existentes siguen con lo propuesto.
ALTER TABLE app.legal_case
    ADD COLUMN IF NOT EXISTS cierre_parroquia          VARCHAR(120),
    ADD COLUMN IF NOT EXISTS cierre_canton             VARCHAR(120),
    ADD COLUMN IF NOT EXISTS cierre_provincia          VARCHAR(120),
    ADD COLUMN IF NOT EXISTS cierre_cuantia            NUMERIC(18, 2),
    ADD COLUMN IF NOT EXISTS cierre_descripcion_inmueble TEXT;

COMMENT ON COLUMN app.legal_case.cierre_parroquia IS 'Parroquia del inmueble para el informe legal (manual; NULL = propuesta).';
COMMENT ON COLUMN app.legal_case.cierre_canton IS 'Cantón del inmueble para el informe legal (manual; NULL = propuesto).';
COMMENT ON COLUMN app.legal_case.cierre_provincia IS 'Provincia del inmueble para el informe legal (manual; NULL = propuesta).';
COMMENT ON COLUMN app.legal_case.cierre_cuantia IS 'Cuantía del informe legal (manual; NULL = monto del préstamo de la minuta).';
COMMENT ON COLUMN app.legal_case.cierre_descripcion_inmueble IS 'Descripción del inmueble para el informe legal (manual; NULL = propuesta).';
