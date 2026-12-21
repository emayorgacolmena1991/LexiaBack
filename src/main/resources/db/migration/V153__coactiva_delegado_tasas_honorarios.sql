-- Coactivas: tasa de honorarios propia por delegado (abogado).
--
-- tasa_honorarios: porcentaje sobre el abono; tasa_iva: IVA sobre los honorarios.
-- Nulas (ambas) = el delegado usa la tasa global vigente de app.coactiva_parametro_honorarios.
-- Los abonos ya registrados conservan la tasa con la que se calcularon (V150).
-- Solo agrega columnas a app.coactiva_delegado; no cambia filas existentes.

ALTER TABLE app.coactiva_delegado
    ADD COLUMN tasa_honorarios NUMERIC(5, 2),
    ADD COLUMN tasa_iva        NUMERIC(5, 2),
    ADD CONSTRAINT ck_coactiva_delegado_tasas_pareja
        CHECK ((tasa_honorarios IS NULL) = (tasa_iva IS NULL)),
    ADD CONSTRAINT ck_coactiva_delegado_tasa_honorarios
        CHECK (tasa_honorarios IS NULL OR tasa_honorarios BETWEEN 0 AND 100),
    ADD CONSTRAINT ck_coactiva_delegado_tasa_iva
        CHECK (tasa_iva IS NULL OR tasa_iva BETWEEN 0 AND 100);
