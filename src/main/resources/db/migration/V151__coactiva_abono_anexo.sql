-- Coactivas: comprobantes (imágenes) adjuntos a cada abono.
--
-- Un abono puede tener varios archivos. Cada fila apunta a un archivo ya guardado en
-- app.coactiva_archivo y lleva un orden para que el informe los muestre en la misma secuencia.
-- Solo agrega una tabla; no cambia filas existentes.

CREATE TABLE app.coactiva_abono_anexo (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       UUID NOT NULL REFERENCES control.tenant (id),
    abono_id        UUID NOT NULL,
    archivo_id      UUID NOT NULL,
    orden           INTEGER NOT NULL DEFAULT 1 CHECK (orden >= 1),
    creado_por      UUID,
    creado_at       TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at      TIMESTAMPTZ,
    UNIQUE (id, tenant_id),
    FOREIGN KEY (abono_id, tenant_id) REFERENCES app.coactiva_abono (id, tenant_id),
    FOREIGN KEY (archivo_id, tenant_id) REFERENCES app.coactiva_archivo (id, tenant_id)
);

CREATE INDEX ix_coactiva_abono_anexo_abono
    ON app.coactiva_abono_anexo (tenant_id, abono_id, orden)
    WHERE deleted_at IS NULL;

CREATE UNIQUE INDEX ux_coactiva_abono_anexo_archivo
    ON app.coactiva_abono_anexo (tenant_id, abono_id, archivo_id)
    WHERE deleted_at IS NULL;

DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY['app.coactiva_abono_anexo']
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
