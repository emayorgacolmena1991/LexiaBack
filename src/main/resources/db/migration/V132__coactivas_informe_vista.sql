-- Vistas guardadas del informe mensual de coactivas ("Mi vista"): las columnas de BASE GENERAL que
-- cada usuario eligió, en su orden. Son de cada usuario dentro de su tenant.

CREATE TABLE app.coactiva_informe_vista (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id   UUID NOT NULL REFERENCES control.tenant (id),
    user_id     UUID NOT NULL,
    nombre      VARCHAR(60) NOT NULL CHECK (length(btrim(nombre)) > 0),
    columnas    VARCHAR(400) NOT NULL CHECK (columnas ~ '^[A-Z]{1,2}(,[A-Z]{1,2})*$'),  -- "A,C,E,J"
    created_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at  TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (tenant_id, user_id, nombre)
);

GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE app.coactiva_informe_vista TO lexia_app;
GRANT SELECT ON TABLE app.coactiva_informe_vista TO lexia_readonly;

ALTER TABLE app.coactiva_informe_vista ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON app.coactiva_informe_vista
    USING (tenant_id = app.current_tenant_id())
    WITH CHECK (tenant_id = app.current_tenant_id());
