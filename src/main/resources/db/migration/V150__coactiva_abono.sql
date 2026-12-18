-- Coactivas: abonos cobrados por expediente, con los honorarios calculados al registrarlos.
--
-- Cada abono guarda las tasas usadas y el desglose de honorarios, para que la providencia y el
-- informe ya emitidos no cambien si luego cambia la tasa vigente. La suma de abonos de un
-- expediente es el "monto retenido". Solo agrega una tabla; no cambia filas existentes.

CREATE TABLE app.coactiva_abono (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           UUID NOT NULL REFERENCES control.tenant (id),
    expediente_id       UUID NOT NULL,
    monto               NUMERIC(12, 2) NOT NULL CHECK (monto > 0),
    fecha               DATE NOT NULL,
    comprobante         VARCHAR(80) NOT NULL,
    tasa_honorarios     NUMERIC(5, 2) NOT NULL CHECK (tasa_honorarios >= 0 AND tasa_honorarios <= 100),
    tasa_iva            NUMERIC(5, 2) NOT NULL CHECK (tasa_iva >= 0 AND tasa_iva <= 100),
    honorarios_base     NUMERIC(12, 2) NOT NULL CHECK (honorarios_base >= 0),
    honorarios_iva      NUMERIC(12, 2) NOT NULL CHECK (honorarios_iva >= 0),
    honorarios_total    NUMERIC(12, 2) NOT NULL CHECK (honorarios_total >= 0),
    creado_por          UUID,
    creado_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ,
    UNIQUE (id, tenant_id),
    FOREIGN KEY (expediente_id, tenant_id) REFERENCES app.coactiva_expediente (id, tenant_id),
    CHECK (honorarios_total = honorarios_base + honorarios_iva)
);

CREATE INDEX ix_coactiva_abono_expediente
    ON app.coactiva_abono (tenant_id, expediente_id)
    WHERE deleted_at IS NULL;

DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY['app.coactiva_abono']
    LOOP
        EXECUTE format('ALTER TABLE %s ENABLE ROW LEVEL SECURITY', tbl);
        EXECUTE format('DROP POLICY IF EXISTS tenant_isolation ON %s', tbl);
        EXECUTE format(
            'CREATE POLICY tenant_isolation ON %s
                USING (tenant_id = app.current_tenant_id())
                WITH CHECK (tenant_id = app.current_tenant_id())',
            tbl);
        EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE %s TO lexia_app', tbl);
        EXECUTE format('GRANT SELECT ON TABLE %s TO lexia_readonly', tbl);
    END LOOP;
END;
$$;
