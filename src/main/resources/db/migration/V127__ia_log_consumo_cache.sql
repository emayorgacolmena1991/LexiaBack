ALTER TABLE app.ia_log_consumo
    ADD COLUMN IF NOT EXISTS cache_creacion_tokens INT NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS cache_lectura_tokens  INT NOT NULL DEFAULT 0;
