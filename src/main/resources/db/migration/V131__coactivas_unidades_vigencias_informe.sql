-- Coactivas, fase 1 de la "nueva idea" (reuniones del 2 y 4 de diciembre; docs/PLAN_COACTIVAS_NUEVA_IDEA.md).
--
-- 1. Unidad de ejecución coactiva (UEC) separada de la agencia: coactiva_oficina sigue siendo la
--    agencia; coactiva_unidad agrupa agencias y lleva la zonal (columnas B y D del informe mensual).
-- 2. Vigencia (desde/hasta) en agencia -> unidad y en delegado <- agencia, para que el informe de un
--    mes pasado salga con la unidad y el delegado que correspondían ese mes. Una asignación no se
--    edita: se cierra (vigente_hasta) y se abre otra.
-- 3. coactiva_informe_mensual: foto del informe entregado a cada delegado.
--
-- Compatibilidad: las columnas nuevas de coactiva_delegado_oficina tienen DEFAULT, así que el código
-- actual (que no las mapea) sigue insertando igual. Sin pg_trgm: ninguna migración crea extensiones.

-- ---------------------------------------------------------------------------
-- 1. Unidades
-- ---------------------------------------------------------------------------
CREATE TABLE app.coactiva_unidad (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       UUID NOT NULL REFERENCES control.tenant (id),
    codigo          VARCHAR(32) NOT NULL,
    nombre          VARCHAR(160) NOT NULL,
    zonal           VARCHAR(20),
    activo          BOOLEAN NOT NULL DEFAULT TRUE,
    sort_order      INTEGER NOT NULL DEFAULT 0,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by      UUID,
    updated_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_by      UUID,
    UNIQUE (id, tenant_id),
    UNIQUE (tenant_id, codigo)
);

-- Agencia -> unidad con vigencia. Una agencia tiene a lo sumo una unidad abierta; que los periodos
-- cerrados no se solapen lo valida el servicio.
CREATE TABLE app.coactiva_unidad_oficina (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       UUID NOT NULL REFERENCES control.tenant (id),
    unidad_id       UUID NOT NULL,
    oficina_codigo  VARCHAR(32) NOT NULL,
    vigente_desde   DATE NOT NULL,
    vigente_hasta   DATE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    created_by      UUID,
    UNIQUE (id, tenant_id),
    CHECK (vigente_hasta IS NULL OR vigente_hasta >= vigente_desde),
    FOREIGN KEY (unidad_id, tenant_id) REFERENCES app.coactiva_unidad (id, tenant_id),
    FOREIGN KEY (tenant_id, oficina_codigo) REFERENCES app.coactiva_oficina (tenant_id, codigo)
);

CREATE UNIQUE INDEX ux_coactiva_unidad_oficina_abierta
    ON app.coactiva_unidad_oficina (tenant_id, oficina_codigo) WHERE vigente_hasta IS NULL;
CREATE INDEX ix_coactiva_unidad_oficina_fecha
    ON app.coactiva_unidad_oficina (tenant_id, oficina_codigo, vigente_desde);
CREATE INDEX ix_coactiva_unidad_oficina_unidad
    ON app.coactiva_unidad_oficina (tenant_id, unidad_id);

-- Semilla: una unidad por cada oficina que hoy es UEC, con su misma agencia desde siempre.
-- Bahía, Calceta, Rocafuerte y las agencias nuevas (Pedro Carbo, Balzar, Empalme, Santa Lucía,
-- Colimes) quedan sin unidad hasta que se asignen desde admin (dudas abiertas con las abogadas).
INSERT INTO app.coactiva_unidad (tenant_id, codigo, nombre, sort_order)
SELECT o.tenant_id, o.codigo, o.nombre, o.sort_order
FROM app.coactiva_oficina o
WHERE o.codigo IN ('PORTOVIEJO', 'MANTA', 'CHONE', 'PEDERNALES', 'GUAYAQUIL', 'DAULE')
ON CONFLICT (tenant_id, codigo) DO NOTHING;

INSERT INTO app.coactiva_unidad_oficina (tenant_id, unidad_id, oficina_codigo, vigente_desde)
SELECT u.tenant_id, u.id, u.codigo, DATE '2000-01-01'
FROM app.coactiva_unidad u
WHERE NOT EXISTS (
    SELECT 1 FROM app.coactiva_unidad_oficina x
    WHERE x.tenant_id = u.tenant_id AND x.oficina_codigo = u.codigo AND x.vigente_hasta IS NULL
);

-- ---------------------------------------------------------------------------
-- 2. Delegado <- agencia con vigencia
-- ---------------------------------------------------------------------------
-- La PK (delegado_id, oficina_codigo) impide que un delegado vuelva a una agencia después de
-- dejarla; pasa a ser id. Las filas actuales quedan vigentes desde el inicio de la delegación
-- (o desde siempre si el delegado no tiene fecha), para no dejar sin delegado los meses pasados.
ALTER TABLE app.coactiva_delegado_oficina
    ADD COLUMN id            UUID NOT NULL DEFAULT gen_random_uuid(),
    ADD COLUMN vigente_desde DATE NOT NULL DEFAULT CURRENT_DATE,
    ADD COLUMN vigente_hasta DATE,
    ADD COLUMN created_at    TIMESTAMPTZ NOT NULL DEFAULT now(),
    ADD COLUMN created_by    UUID;

UPDATE app.coactiva_delegado_oficina r
SET vigente_desde = COALESCE(d.vigente_desde, DATE '2000-01-01')
FROM app.coactiva_delegado d
WHERE d.id = r.delegado_id AND d.tenant_id = r.tenant_id;

ALTER TABLE app.coactiva_delegado_oficina DROP CONSTRAINT coactiva_delegado_oficina_pkey;
ALTER TABLE app.coactiva_delegado_oficina ADD PRIMARY KEY (id);
ALTER TABLE app.coactiva_delegado_oficina
    ADD CONSTRAINT ck_coactiva_delegado_oficina_vigencia
        CHECK (vigente_hasta IS NULL OR vigente_hasta >= vigente_desde);

-- Un delegado no puede tener dos asignaciones abiertas a la misma agencia. Varias agencias por
-- delegado y varios delegados por agencia (Guayaquil) siguen permitidos.
CREATE UNIQUE INDEX ux_coactiva_delegado_oficina_abierta
    ON app.coactiva_delegado_oficina (tenant_id, delegado_id, oficina_codigo) WHERE vigente_hasta IS NULL;
CREATE INDEX ix_coactiva_delegado_oficina_fecha
    ON app.coactiva_delegado_oficina (tenant_id, oficina_codigo, vigente_desde);

-- ---------------------------------------------------------------------------
-- 3. Foto del informe mensual entregado
-- ---------------------------------------------------------------------------
CREATE TABLE app.coactiva_informe_mensual (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           UUID NOT NULL REFERENCES control.tenant (id),
    periodo             CHAR(7) NOT NULL CHECK (periodo ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    periodo_anterior    CHAR(7) CHECK (periodo_anterior ~ '^[0-9]{4}-(0[1-9]|1[0-2])$'),
    tipo                VARCHAR(8) NOT NULL CHECK (tipo IN ('LARGO', 'CORTO')),
    delegado_id         UUID,
    delegado_nombre     VARCHAR(200),
    unidad_id           UUID,
    filas               JSONB NOT NULL DEFAULT '[]'::jsonb,
    total               INTEGER NOT NULL DEFAULT 0,
    archivo_id          UUID,
    estado              VARCHAR(12) NOT NULL DEFAULT 'BORRADOR' CHECK (estado IN ('BORRADOR', 'ENTREGADO')),
    generado_por        UUID,
    generado_at         TIMESTAMPTZ NOT NULL DEFAULT now(),
    entregado_por       UUID,
    entregado_at        TIMESTAMPTZ,
    UNIQUE (id, tenant_id),
    FOREIGN KEY (delegado_id, tenant_id) REFERENCES app.coactiva_delegado (id, tenant_id),
    FOREIGN KEY (unidad_id, tenant_id) REFERENCES app.coactiva_unidad (id, tenant_id),
    FOREIGN KEY (archivo_id, tenant_id) REFERENCES app.coactiva_archivo (id, tenant_id)
);

-- Un solo informe entregado por mes, tipo y delegado (el "sin delegado" cuenta como uno).
CREATE UNIQUE INDEX ux_coactiva_informe_mensual_entregado
    ON app.coactiva_informe_mensual (tenant_id, periodo, tipo, delegado_id) NULLS NOT DISTINCT
    WHERE estado = 'ENTREGADO';
CREATE INDEX ix_coactiva_informe_mensual_periodo
    ON app.coactiva_informe_mensual (tenant_id, periodo);

-- ---------------------------------------------------------------------------
-- 4. RLS y permisos (coactiva_delegado_oficina ya tiene RLS desde V50)
-- ---------------------------------------------------------------------------
DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'app.coactiva_unidad', 'app.coactiva_unidad_oficina', 'app.coactiva_informe_mensual'
    ]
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
