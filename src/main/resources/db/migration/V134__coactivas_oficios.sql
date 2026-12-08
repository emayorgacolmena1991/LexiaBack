-- Coactivas, fase 2: oficios (SB, SEPS, LEV, EMB, MDT, ANT/ATM/EMOV/CTE, EBI).
--
-- Un oficio cubre uno o varios juicios (coactiva_oficio_expediente). El número sigue el formato
-- NNNN-AAAA-<SIGLAS>-<TIPO>-<ENTIDAD>, una secuencia por tipo y año. La matriz de las abogadas trae
-- números repetidos: los importados no son únicos y quedan marcados para revisión; los que emite
-- Lexia sí lo son. Los embargos (EMB) llevan una o varias líneas (banco, cuentas, monto, trámite).
--
-- Solo agrega tablas, parámetros y agencias; no cambia filas existentes.

-- ---------------------------------------------------------------------------
-- 1. Oficio
-- ---------------------------------------------------------------------------
CREATE TABLE app.coactiva_oficio (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           UUID NOT NULL REFERENCES control.tenant (id),
    tipo                VARCHAR(8) NOT NULL CHECK (tipo ~ '^[A-Z]{2,8}$'),
    anio                INTEGER NOT NULL CHECK (anio BETWEEN 2000 AND 2100),
    secuencial          INTEGER NOT NULL CHECK (secuencial > 0),
    numero              VARCHAR(160) NOT NULL,
    numero_normalizado  VARCHAR(160) NOT NULL,
    origen              VARCHAR(12) NOT NULL CHECK (origen IN ('IMPORTADO', 'LEXIA', 'MANUAL')),
    pestana_origen      VARCHAR(60),
    clave_importacion   VARCHAR(300),
    sucursal_texto      VARCHAR(80),
    oficina_codigo      VARCHAR(32),
    provincia           VARCHAR(80),
    objetivo            VARCHAR(200),
    entidad_destino     VARCHAR(200),
    proceso_texto       VARCHAR(200),
    fecha_providencia   DATE,
    parte               VARCHAR(40),
    coactivado          VARCHAR(300),
    cedula              VARCHAR(20),
    fecha_oficio        DATE,
    fecha_envio         DATE,
    nro_tramite         VARCHAR(80),
    respuesta_numero    VARCHAR(120),
    respuesta_fecha     DATE,
    revision            BOOLEAN NOT NULL DEFAULT FALSE,
    motivos_revision    TEXT,
    editado_en_lexia    BOOLEAN NOT NULL DEFAULT FALSE,
    creado_por          UUID,
    creado_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    actualizado_por     UUID,
    actualizado_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    deleted_at          TIMESTAMPTZ,
    UNIQUE (id, tenant_id),
    CHECK (origen <> 'IMPORTADO' OR clave_importacion IS NOT NULL),
    FOREIGN KEY (tenant_id, oficina_codigo) REFERENCES app.coactiva_oficina (tenant_id, codigo)
);

-- Repetidos permitidos solo en lo importado; Lexia no vuelve a emitir un número.
CREATE UNIQUE INDEX ux_coactiva_oficio_numero_lexia
    ON app.coactiva_oficio (tenant_id, tipo, anio, secuencial)
    WHERE origen <> 'IMPORTADO' AND deleted_at IS NULL;
CREATE UNIQUE INDEX ux_coactiva_oficio_importacion
    ON app.coactiva_oficio (tenant_id, clave_importacion)
    WHERE origen = 'IMPORTADO';
CREATE INDEX ix_coactiva_oficio_tipo_anio
    ON app.coactiva_oficio (tenant_id, tipo, anio, secuencial);

-- ---------------------------------------------------------------------------
-- 2. Oficio <-> expediente. SUGERIDO hasta que la abogada lo confirma.
-- ---------------------------------------------------------------------------
CREATE TABLE app.coactiva_oficio_expediente (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           UUID NOT NULL REFERENCES control.tenant (id),
    oficio_id           UUID NOT NULL,
    expediente_id       UUID NOT NULL,
    estado              VARCHAR(12) NOT NULL CHECK (estado IN ('VINCULADO', 'SUGERIDO')),
    motivo              VARCHAR(24) NOT NULL
        CHECK (motivo IN ('JUICIO', 'CEDULA', 'FECHA_MEDIDA', 'FECHA_IA', 'MANUAL')),
    confirmado_por      UUID,
    confirmado_at       TIMESTAMPTZ,
    creado_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (oficio_id, expediente_id),
    FOREIGN KEY (oficio_id, tenant_id) REFERENCES app.coactiva_oficio (id, tenant_id) ON DELETE CASCADE,
    FOREIGN KEY (expediente_id, tenant_id) REFERENCES app.coactiva_expediente (id, tenant_id)
);

CREATE INDEX ix_coactiva_oficio_expediente_exp
    ON app.coactiva_oficio_expediente (tenant_id, expediente_id);

-- ---------------------------------------------------------------------------
-- 3. Líneas de embargo (pestaña EMBARGOS): un oficio, varias cuentas o bancos.
-- ---------------------------------------------------------------------------
CREATE TABLE app.coactiva_oficio_embargo (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id           UUID NOT NULL REFERENCES control.tenant (id),
    oficio_id           UUID NOT NULL,
    orden               INTEGER NOT NULL DEFAULT 1,
    monto               NUMERIC(14, 2),
    entidad_financiera  VARCHAR(160),
    oficio_banco        VARCHAR(120),
    cuentas             VARCHAR(400),
    nro_tramite         VARCHAR(80),
    fecha_oficio        DATE,
    fecha_envio         DATE,
    transferido         BOOLEAN,
    gestion             VARCHAR(300),
    actualizado_por     UUID,
    actualizado_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    FOREIGN KEY (oficio_id, tenant_id) REFERENCES app.coactiva_oficio (id, tenant_id) ON DELETE CASCADE
);

CREATE INDEX ix_coactiva_oficio_embargo_oficio ON app.coactiva_oficio_embargo (tenant_id, oficio_id);

-- ---------------------------------------------------------------------------
-- 4. Secuencia por tipo y año (último número emitido o importado).
-- ---------------------------------------------------------------------------
CREATE TABLE app.coactiva_oficio_secuencia (
    tenant_id           UUID NOT NULL REFERENCES control.tenant (id),
    tipo                VARCHAR(8) NOT NULL,
    anio                INTEGER NOT NULL,
    ultimo              INTEGER NOT NULL DEFAULT 0 CHECK (ultimo >= 0),
    actualizado_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    PRIMARY KEY (tenant_id, tipo, anio)
);

DO $$
DECLARE
    tbl TEXT;
BEGIN
    FOREACH tbl IN ARRAY ARRAY[
        'app.coactiva_oficio', 'app.coactiva_oficio_expediente',
        'app.coactiva_oficio_embargo', 'app.coactiva_oficio_secuencia']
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

-- ---------------------------------------------------------------------------
-- 5. Siglas del estudio y entidad del número de oficio, por tenant. Valores del estudio actual
--    para los tenants que ya usan coactivas; se cambian desde tenant_parameter.
-- ---------------------------------------------------------------------------
INSERT INTO app.tenant_parameter (tenant_id, param_key, param_value)
SELECT DISTINCT o.tenant_id, v.param_key, v.param_value
FROM app.coactiva_oficina o
CROSS JOIN (
    VALUES
        ('coactivas_oficio_siglas', 'MXBM'),
        ('coactivas_oficio_entidad', 'BANECUADOR B.P.')
) AS v(param_key, param_value)
ON CONFLICT (tenant_id, param_key) DO NOTHING;

-- ---------------------------------------------------------------------------
-- 6. Agencias que aparecen en la matriz de oficios y faltaban en el catálogo (solo INSERT).
--    El Carmen -> unidad Chone, Jipijapa -> unidad Manta, Flavio Alfaro -> unidad Pedernales.
-- ---------------------------------------------------------------------------
INSERT INTO app.coactiva_oficina (tenant_id, codigo, nombre, provincia, sort_order)
SELECT t.tenant_id, v.codigo, v.nombre, 'Manabí', v.sort_order
FROM (SELECT DISTINCT tenant_id FROM app.coactiva_oficina WHERE codigo = 'PORTOVIEJO') t
CROSS JOIN (
    VALUES
        ('EL_CARMEN', 'El Carmen', 20),
        ('JIPIJAPA', 'Jipijapa', 21),
        ('FLAVIO_ALFARO', 'Flavio Alfaro', 22)
) AS v(codigo, nombre, sort_order)
ON CONFLICT (tenant_id, codigo) DO NOTHING;

INSERT INTO app.coactiva_unidad_oficina (tenant_id, unidad_id, oficina_codigo, vigente_desde)
SELECT u.tenant_id, u.id, v.oficina, DATE '2000-01-01'
FROM (
    VALUES ('EL_CARMEN', 'CHONE'), ('JIPIJAPA', 'MANTA'), ('FLAVIO_ALFARO', 'PEDERNALES')
) AS v(oficina, unidad)
JOIN app.coactiva_unidad u ON u.codigo = v.unidad
JOIN app.coactiva_oficina o ON o.tenant_id = u.tenant_id AND o.codigo = v.oficina
WHERE NOT EXISTS (
    SELECT 1 FROM app.coactiva_unidad_oficina x
    WHERE x.tenant_id = u.tenant_id AND x.oficina_codigo = v.oficina AND x.vigente_hasta IS NULL
);
