-- Paso 6: borrado lógico de lotes de ingesta masiva. Los listados y la lectura del lote excluyen
-- los borrados (cargar filtra deleted_at IS NULL). Los expedientes y borradores no se tocan.
ALTER TABLE app.ingesta_lote
  ADD COLUMN IF NOT EXISTS deleted_at TIMESTAMPTZ,
  ADD COLUMN IF NOT EXISTS deleted_by UUID;

CREATE INDEX IF NOT EXISTS idx_ingesta_lote_activos
  ON app.ingesta_lote (tenant_id, created_at DESC)
  WHERE deleted_at IS NULL;
