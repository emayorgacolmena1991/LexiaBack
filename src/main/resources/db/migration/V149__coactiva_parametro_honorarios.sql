-- Coactivas: tasas de honorarios con vigencia por tenant.
--
-- Guarda el porcentaje sobre el abono (tasa_honorarios) y el IVA sobre los honorarios (tasa_iva).
-- Cada fila tiene una vigencia; las providencias e informes ya emitidos conservan la tasa vigente
-- a su fecha. Solo agrega una tabla; no cambia filas existentes.

CREATE TABLE app.coactiva_parametro_honorarios (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       UUID NOT NULL REFERENCES control.tenant (id),
    tasa_honorarios NUMERIC(5, 2) NOT NULL CHECK (tasa_honorarios >= 0 AND tasa_honorarios <= 100),
    tasa_iva        NUMERIC(5, 2) NOT NULL CHECK (tasa_iva >= 0 AND tasa_iva <= 100),
    vigente_desde   DATE NOT NULL,
    vigente_hasta   DATE,
    creado_por      UUID,
    creado_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    actualizado_por UUID,
    actualizado_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK (vigente_hasta IS NULL OR vigente_hasta >= vigente_desde)
);

-- Una sola vigencia que empieza en cada fecha por tenant.
CREATE UNIQUE INDEX ux_coactiva_parametro_honorarios_desde
    ON app.coactiva_parametro_honorarios (tenant_id, vigente_desde);

DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY['app.coactiva_parametro_honorarios']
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
