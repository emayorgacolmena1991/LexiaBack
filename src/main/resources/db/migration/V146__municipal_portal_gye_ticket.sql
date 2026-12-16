-- Portal municipal Alcabala (Guayaquil): credenciales por notaría y rastreo de tickets de pago.
-- Versión Flyway V146 (antes V136 en develop): V136/V137 reservados para cotejo en BD compartida.

CREATE TABLE control.municipal_portal_config (
    code                VARCHAR(64) PRIMARY KEY,
    display_name        VARCHAR(200) NOT NULL,
    app_base_url        VARCHAR(512) NOT NULL,
    b2c_policy          VARCHAR(200) NOT NULL,
    oauth_client_id     VARCHAR(64) NOT NULL,
    oauth_redirect_uri  VARCHAR(512) NOT NULL,
    oauth_scope         VARCHAR(512) NOT NULL,
    inbox_hash_path     VARCHAR(64) NOT NULL DEFAULT '#/inbox',
    filter_hash_path    VARCHAR(64) NOT NULL DEFAULT '#/Filter',
    active              BOOLEAN NOT NULL DEFAULT TRUE,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at          TIMESTAMPTZ NOT NULL DEFAULT now()
);

COMMENT ON TABLE control.municipal_portal_config IS
    'Configuración del portal externo (URLs OAuth estables; el authorize completo se arma en runtime).';

CREATE TABLE control.municipal_portal_credential (
    notary_tenant_id        UUID PRIMARY KEY REFERENCES control.tenant (id) ON DELETE CASCADE,
    portal_code             VARCHAR(64) NOT NULL REFERENCES control.municipal_portal_config (code),
    logon_identifier        VARCHAR(64) NOT NULL,
    password_ciphertext     TEXT NOT NULL,
    configured_by_user_id   UUID NOT NULL REFERENCES app.app_user (id),
    configured_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    last_login_at           TIMESTAMPTZ,
    last_login_ok           BOOLEAN,
    last_login_error        TEXT
);

COMMENT ON TABLE control.municipal_portal_credential IS
    'Credenciales del portal municipal almacenadas cifradas (AES-GCM vía SecretCipher).';

CREATE TABLE control.municipal_ticket_track (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    remision_id             UUID NOT NULL UNIQUE REFERENCES control.notary_remision (id) ON DELETE CASCADE,
    firm_tenant_id          UUID NOT NULL,
    notary_tenant_id        UUID NOT NULL,
    firm_legal_case_id      UUID NOT NULL,
    emitido_por_user_id     UUID,
    portal_code             VARCHAR(64) NOT NULL REFERENCES control.municipal_portal_config (code),
    codigo_catastral        VARCHAR(80),
    estado                  VARCHAR(40) NOT NULL,
    portal_solicitud        VARCHAR(40),
    portal_tramite          VARCHAR(40),
    portal_estado           VARCHAR(80),
    ticket_storage_key      VARCHAR(512),
    ticket_file_name        VARCHAR(255),
    next_check_at           TIMESTAMPTZ NOT NULL DEFAULT now(),
    check_count             INT NOT NULL DEFAULT 0,
    ticket_ready_at         TIMESTAMPTZ,
    notified_at             TIMESTAMPTZ,
    last_error              TEXT,
    created_at              TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at              TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX municipal_ticket_track_notary_next
    ON control.municipal_ticket_track (notary_tenant_id, next_check_at)
    WHERE notified_at IS NULL;

CREATE INDEX municipal_ticket_track_firm_case
    ON control.municipal_ticket_track (firm_tenant_id, firm_legal_case_id);

COMMENT ON TABLE control.municipal_ticket_track IS
    'Seguimiento de orden de pago / ticket en portal municipal por remisión a notaría.';

INSERT INTO control.municipal_portal_config (
    code,
    display_name,
    app_base_url,
    b2c_policy,
    oauth_client_id,
    oauth_redirect_uri,
    oauth_scope
) VALUES (
    'MUNICIPIO_GYE_ALCABALA',
    'Municipio de Guayaquil · Alcabala / Plusvalía',
    'https://mg-sc-std-web-prd-app-01.azurewebsites.net/AlcabalaExt/',
    'b2c_1a_signup_signin',
    'b2866d41-a600-4eab-a535-c2218c66086e',
    'https://mg-sc-std-web-prd-app-01.azurewebsites.net/AlcabalaExt/',
    'openid offline_access https://municipiogye.onmicrosoft.com/api/APPS-SC-STD/read https://municipiogye.onmicrosoft.com/api/APPS-SC-STD/write'
);

INSERT INTO app.permission (id, code, name, module_code) VALUES
    (gen_random_uuid(), 'notaria:portal-municipal:configurar', 'Configurar acceso al portal municipal', 'notaria'),
    (gen_random_uuid(), 'notaria:portal-municipal:leer', 'Ver estado de tickets municipales', 'notaria')
ON CONFLICT (code) DO NOTHING;

INSERT INTO app.role_permission (role_id, permission_id, tenant_id)
SELECT r.id, p.id, r.tenant_id
FROM app.role r
JOIN app.permission p ON p.code IN (
    'notaria:portal-municipal:configurar',
    'notaria:portal-municipal:leer'
)
WHERE r.code IN ('ADMIN', 'ABOGADO_SENIOR')
ON CONFLICT DO NOTHING;

INSERT INTO app.role_permission (role_id, permission_id, tenant_id)
SELECT r.id, p.id, r.tenant_id
FROM app.role r
JOIN app.permission p ON p.code = 'notaria:portal-municipal:leer'
WHERE r.code = 'ANALISTA'
ON CONFLICT DO NOTHING;

GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE control.municipal_portal_config TO lexia_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE control.municipal_portal_credential TO lexia_app;
GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE control.municipal_ticket_track TO lexia_app;
GRANT SELECT ON TABLE control.municipal_portal_config TO lexia_readonly;
GRANT SELECT ON TABLE control.municipal_portal_credential TO lexia_readonly;
GRANT SELECT ON TABLE control.municipal_ticket_track TO lexia_readonly;