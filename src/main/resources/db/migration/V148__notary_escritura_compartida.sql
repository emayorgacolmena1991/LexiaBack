-- Escrituras que la notaría comparte con el bufete de la remisión.

-- Regla 1.1: esta tabla NO lleva tenant_id ni RLS, igual que control.notary_escritura (V96): es
-- el esquema de intercambio entre bufete y notaría. El acceso se controla en código
-- (NotaryEscrituraService: la notaría destino comparte; NotaryCrossTenantService/NotaryEscrituraService:
-- el bufete de la remisión lee solo las compartidas). Las filas solo llegan por esas rutas.

CREATE TABLE control.notary_escritura_compartida (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    escritura_id    UUID NOT NULL UNIQUE REFERENCES control.notary_escritura (id) ON DELETE CASCADE,
    remision_id     UUID NOT NULL REFERENCES control.notary_remision (id) ON DELETE CASCADE,
    compartida_por  UUID REFERENCES app.app_user (id),
    compartida_en   TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX ix_notary_escritura_compartida_remision
    ON control.notary_escritura_compartida (remision_id, compartida_en DESC);

COMMENT ON TABLE control.notary_escritura_compartida IS
    'Escritura de la notaría compartida con el bufete. Inmutable: una fila por escritura, sin descompartir.';

-- Como V96: sin UPDATE ni DELETE para la aplicación. Control solo recibe SELECT por defecto (V93).
GRANT SELECT, INSERT ON TABLE control.notary_escritura_compartida TO lexia_app;
GRANT SELECT ON TABLE control.notary_escritura_compartida TO lexia_readonly;
