-- Coactivas: validación del checklist del expediente.
--
-- Un ítem del checklist (Actuación) cuenta como hecho si tiene un archivo aprobado o si está validado
-- aquí. La validación puede venir de la IA (la abogada acepta la detección con un clic) o hacerse a
-- mano. Siempre se guarda quién la hizo y cuándo.
--
-- Solo agrega una tabla. No cambia filas existentes.

CREATE TABLE app.coactiva_checklist_validacion (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id     UUID NOT NULL REFERENCES control.tenant(id),
    expediente_id UUID NOT NULL,
    item_codigo   VARCHAR(40) NOT NULL,
    origen        VARCHAR(12) NOT NULL CHECK (origen IN ('IA', 'MANUAL')),
    validado_por  UUID NOT NULL,
    validado_at   TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT coactiva_checklist_validacion_expediente_fk
        FOREIGN KEY (expediente_id, tenant_id) REFERENCES app.coactiva_expediente (id, tenant_id),
    CONSTRAINT ux_coactiva_checklist_validacion UNIQUE (tenant_id, expediente_id, item_codigo)
);

DO $$
BEGIN
    ALTER TABLE app.coactiva_checklist_validacion ENABLE ROW LEVEL SECURITY;
    DROP POLICY IF EXISTS tenant_isolation ON app.coactiva_checklist_validacion;
    CREATE POLICY tenant_isolation ON app.coactiva_checklist_validacion
        USING (tenant_id = app.current_tenant_id())
        WITH CHECK (tenant_id = app.current_tenant_id());
    GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE app.coactiva_checklist_validacion TO lexia_app;
    GRANT SELECT ON TABLE app.coactiva_checklist_validacion TO lexia_readonly;
END;
$$;

-- ---------------------------------------------------------------------------
-- Notificaciones OPI por persona: fuente de la sugerencia «fecha de citación OPI».
-- Aplica a los análisis nuevos y a los que la abogada reanalice con el botón; no reanaliza nada.
-- Una boleta sin fecha o sin firma no cuenta como notificada (en Daule es frecuente).
-- ---------------------------------------------------------------------------
UPDATE app.coactiva_prompt_catalog
SET system_prompt = system_prompt || $n$

Notificaciones OPI: en datos_extraidos.notificaciones_opi lista cada notificación de cada persona citada (titular, codeudores y garantes), con: persona (nombre tal como figura), identificacion (cédula o RUC si consta), medio ("PERSONAL", "BOLETA" o "CORREO"), numero_boleta (si consta), fecha (AAAA-MM-DD, o null si no consta) y firmada (true solo si la razón tiene la firma o la constancia de quien recibió; false si no). Regla de citación por persona: queda citada con 1 notificación PERSONAL con fecha y firma, o con 2 BOLETAS con fecha y firma, o con 1 CORREO con fecha. Una sola boleta NO cita. Una boleta sin fecha o sin firma no cuenta. No inventes fechas ni firmas. Si no consta ninguna notificación, deja la lista vacía.
$n$,
    updated_at = now()
WHERE tipo_documento = 'EXPEDIENTE_UNIFICADO' AND activo;

-- ---------------------------------------------------------------------------
-- Oficios detectados por la IA en el expediente que la abogada registra como oficio (origen IA).
-- Amplía el check de origen; no cambia filas existentes.
-- ---------------------------------------------------------------------------
ALTER TABLE app.coactiva_oficio DROP CONSTRAINT coactiva_oficio_origen_check;
ALTER TABLE app.coactiva_oficio ADD CONSTRAINT coactiva_oficio_origen_check
    CHECK (origen IN ('IMPORTADO', 'LEXIA', 'MANUAL', 'IA'));

-- Oficios IA: número en texto libre (oficios viejos de otros abogados), tipo/año/secuencial nulos
-- y fojas de origen para marcar el detectado como registrado. Nunca ocupan la secuencia.
ALTER TABLE app.coactiva_oficio ALTER COLUMN tipo DROP NOT NULL;
ALTER TABLE app.coactiva_oficio ALTER COLUMN anio DROP NOT NULL;
ALTER TABLE app.coactiva_oficio ALTER COLUMN secuencial DROP NOT NULL;
ALTER TABLE app.coactiva_oficio ADD COLUMN foja_inicio INTEGER;
ALTER TABLE app.coactiva_oficio ADD COLUMN foja_fin INTEGER;
ALTER TABLE app.coactiva_oficio ADD CONSTRAINT coactiva_oficio_numerado_check
    CHECK (origen = 'IA' OR (tipo IS NOT NULL AND anio IS NOT NULL AND secuencial IS NOT NULL));
DROP INDEX app.ux_coactiva_oficio_numero_lexia;
CREATE UNIQUE INDEX ux_coactiva_oficio_numero_lexia
    ON app.coactiva_oficio (tenant_id, tipo, anio, secuencial)
    WHERE origen NOT IN ('IMPORTADO', 'IA') AND deleted_at IS NULL;
