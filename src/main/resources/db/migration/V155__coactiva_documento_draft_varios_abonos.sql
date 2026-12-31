-- Coactivas: una providencia o un informe de honorarios para varios abonos a la vez.
--
-- El borrador de un solo abono sigue usando abono_id. El de varios deja abono_id nulo, guarda sus
-- abonos en la tabla nueva y se identifica por abonos_clave (SHA-256 de los ids ordenados).
-- Solo agrega una columna y una tabla, y ajusta un índice; no modifica filas existentes.

ALTER TABLE app.coactiva_documento_draft
    ADD COLUMN abonos_clave VARCHAR(64),
    ADD CONSTRAINT uq_coactiva_documento_draft_id_tenant UNIQUE (id, tenant_id),
    ADD CONSTRAINT ck_coactiva_documento_draft_abonos
        CHECK (abono_id IS NULL OR abonos_clave IS NULL);

-- El borrador general es el que no tiene ni un abono ni varios.
DROP INDEX app.ux_coactiva_documento_draft_general;

CREATE UNIQUE INDEX ux_coactiva_documento_draft_general
    ON app.coactiva_documento_draft (tenant_id, expediente_id, actuacion_tipo)
    WHERE abono_id IS NULL AND abonos_clave IS NULL;

-- Un borrador por conjunto de abonos, expediente y tipo.
CREATE UNIQUE INDEX ux_coactiva_documento_draft_varios
    ON app.coactiva_documento_draft (tenant_id, expediente_id, actuacion_tipo, abonos_clave)
    WHERE abonos_clave IS NOT NULL;

CREATE TABLE app.coactiva_documento_draft_abono (
    tenant_id   UUID NOT NULL REFERENCES control.tenant (id),
    draft_id    UUID NOT NULL,
    abono_id    UUID NOT NULL,
    PRIMARY KEY (draft_id, abono_id),
    FOREIGN KEY (draft_id, tenant_id) REFERENCES app.coactiva_documento_draft (id, tenant_id),
    FOREIGN KEY (abono_id, tenant_id) REFERENCES app.coactiva_abono (id, tenant_id)
);

CREATE INDEX ix_coactiva_documento_draft_abono_abono
    ON app.coactiva_documento_draft_abono (tenant_id, abono_id);

COMMENT ON TABLE app.coactiva_documento_draft_abono IS
    'Abonos incluidos en un documento de honorarios que cubre varios.';

ALTER TABLE app.coactiva_documento_draft_abono ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS tenant_isolation ON app.coactiva_documento_draft_abono;

CREATE POLICY tenant_isolation ON app.coactiva_documento_draft_abono
    USING (tenant_id = app.current_tenant_id())
    WITH CHECK (tenant_id = app.current_tenant_id());

GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE app.coactiva_documento_draft_abono TO lexia_app;
GRANT SELECT ON TABLE app.coactiva_documento_draft_abono TO lexia_readonly;
