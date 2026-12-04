-- Paso 9: resolución de hallazgos por clave (no cuentan para el semáforo) y
-- archivado de documentos originales tras separar un PDF (no se borran).

CREATE TABLE IF NOT EXISTS app.hallazgo_resolucion (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       UUID NOT NULL REFERENCES control.tenant (id),
    expediente_id   UUID NOT NULL,
    clave           VARCHAR(120) NOT NULL,
    nota            TEXT NOT NULL CHECK (length(btrim(nota)) >= 10),
    resuelto_por    UUID NOT NULL,
    resuelto_en     TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT ux_hallazgo_resolucion UNIQUE (tenant_id, expediente_id, clave)
);

GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE app.hallazgo_resolucion TO lexia_app;
GRANT SELECT ON TABLE app.hallazgo_resolucion TO lexia_readonly;

DO $$
BEGIN
    ALTER TABLE app.hallazgo_resolucion ENABLE ROW LEVEL SECURITY;

    IF NOT EXISTS (SELECT 1 FROM pg_policies WHERE policyname = 'tenant_isolation' AND tablename = 'hallazgo_resolucion') THEN
        CREATE POLICY tenant_isolation ON app.hallazgo_resolucion
            USING (tenant_id = app.current_tenant_id())
            WITH CHECK (tenant_id = app.current_tenant_id());
    END IF;
END $$;

ALTER TABLE app.document
    ADD COLUMN IF NOT EXISTS archivado_at TIMESTAMPTZ,
    ADD COLUMN IF NOT EXISTS archivado_por UUID;
