-- Coactivas: borradores de documento por abono.
--
-- Hasta ahora cada expediente tenía un solo borrador por tipo de documento, así que el informe
-- de honorarios salía siempre con el último abono. Con abono_id, cada abono tiene su propia
-- providencia e informe. Los borradores sin abono (todos los demás documentos) siguen igual.
-- Solo agrega una columna y cambia la unicidad; no modifica filas existentes.

-- Quita la restricción UNIQUE (tenant_id, expediente_id, actuacion_tipo) sin depender de su nombre.
DO $$
DECLARE
    c RECORD;
BEGIN
    FOR c IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'app.coactiva_documento_draft'::regclass
          AND contype = 'u'
    LOOP
        EXECUTE format('ALTER TABLE app.coactiva_documento_draft DROP CONSTRAINT %I', c.conname);
    END LOOP;
END;
$$;

ALTER TABLE app.coactiva_documento_draft
    ADD COLUMN abono_id UUID;

ALTER TABLE app.coactiva_documento_draft
    ADD CONSTRAINT fk_coactiva_documento_draft_abono
        FOREIGN KEY (abono_id, tenant_id) REFERENCES app.coactiva_abono (id, tenant_id);

-- Un borrador general por expediente y tipo (abono_id nulo).
CREATE UNIQUE INDEX ux_coactiva_documento_draft_general
    ON app.coactiva_documento_draft (tenant_id, expediente_id, actuacion_tipo)
    WHERE abono_id IS NULL;

-- Un borrador por abono, expediente y tipo.
CREATE UNIQUE INDEX ux_coactiva_documento_draft_abono
    ON app.coactiva_documento_draft (tenant_id, expediente_id, actuacion_tipo, abono_id)
    WHERE abono_id IS NOT NULL;
