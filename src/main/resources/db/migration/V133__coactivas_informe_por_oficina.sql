-- Coactivas: informe mensual por oficina (decidido el 07/12).
--
-- La V131 creó coactiva_informe_mensual como un informe por delegado con todas sus filas. Se decidió
-- un informe por mes para todo el estudio, armado agregando oficina por oficina: cada oficina guarda
-- la foto de sus filas al cierre del mes, para que el Excel descargado después sea el mismo que se armó.
-- Ningún código usó la tabla de la V131; si tuviera filas, la migración se detiene en vez de borrarlas.

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM app.coactiva_informe_mensual) THEN
        RAISE EXCEPTION 'app.coactiva_informe_mensual tiene datos; revisar antes de migrar (V133)';
    END IF;
END;
$$;

DROP TABLE app.coactiva_informe_mensual;

CREATE TABLE app.coactiva_informe_mensual (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           UUID NOT NULL REFERENCES control.tenant (id),
    periodo             VARCHAR(7) NOT NULL CHECK (periodo ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    estado              VARCHAR(12) NOT NULL DEFAULT 'BORRADOR' CHECK (estado IN ('BORRADOR', 'ENTREGADO')),
    creado_por          UUID,
    creado_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    entregado_por       UUID,
    entregado_at        TIMESTAMPTZ,
    UNIQUE (id, tenant_id),
    UNIQUE (tenant_id, periodo),
    CHECK (estado = 'BORRADOR' OR entregado_at IS NOT NULL)
);

CREATE TABLE app.coactiva_informe_oficina (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           UUID NOT NULL REFERENCES control.tenant (id),
    informe_id          UUID NOT NULL,
    oficina_codigo      VARCHAR(32) NOT NULL,
    filas               JSONB NOT NULL DEFAULT '[]'::jsonb,
    total               INTEGER NOT NULL DEFAULT 0,
    sin_etapa           INTEGER NOT NULL DEFAULT 0,
    agregado_por        UUID,
    agregado_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    actualizado_por     UUID,
    actualizado_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (informe_id, oficina_codigo),
    FOREIGN KEY (informe_id, tenant_id) REFERENCES app.coactiva_informe_mensual (id, tenant_id) ON DELETE CASCADE,
    FOREIGN KEY (tenant_id, oficina_codigo) REFERENCES app.coactiva_oficina (tenant_id, codigo)
);

CREATE INDEX ix_coactiva_informe_oficina_tenant ON app.coactiva_informe_oficina (tenant_id, informe_id);

DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY['app.coactiva_informe_mensual', 'app.coactiva_informe_oficina']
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
