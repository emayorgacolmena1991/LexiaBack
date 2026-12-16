-- Fase 3 del cotejo IA: regla, evidencia literal, confianza y marca de revisión por observación.
-- Versión 136: repo llega a V128 y la BD compartida a V135 (otras ramas).
ALTER TABLE app.title_observation
    ADD COLUMN IF NOT EXISTS regla VARCHAR(16),
    ADD COLUMN IF NOT EXISTS evidencia VARCHAR(200),
    ADD COLUMN IF NOT EXISTS confianza NUMERIC(4,3),
    ADD COLUMN IF NOT EXISTS requiere_revision BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN IF NOT EXISTS marcada_incorrecta BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE app.title_observation
    ADD CONSTRAINT ck_title_observation_confianza
    CHECK (confianza IS NULL OR (confianza >= 0 AND confianza <= 1));
