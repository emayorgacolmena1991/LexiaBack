-- Fojas de los expedientes ya analizados: se cuentan las marcas "--- FOJA n ---" del OCR
-- guardado del PDF vigente. Solo llena las vacías; un valor escrito a mano no cambia.
UPDATE app.coactiva_expediente e
SET fojas = c.fojas
FROM (
    SELECT a.id AS archivo_id,
           (length(E'\n' || d.texto_ocr) - length(replace(E'\n' || d.texto_ocr, E'\n--- FOJA ', '')))
               / length(E'\n--- FOJA ') AS fojas
    FROM app.coactiva_archivo a
    JOIN LATERAL (
        SELECT dc.texto_ocr
        FROM app.documento_cache dc
        WHERE dc.tenant_id = a.tenant_id
          AND dc.sha256 = a.sha256
          AND dc.version_prompt = 'coactiva-ocr-v1'
          AND dc.texto_ocr IS NOT NULL
        ORDER BY dc.created_at DESC
        LIMIT 1
    ) d ON true
) c
WHERE e.analisis_archivo_id = c.archivo_id
  AND e.fojas IS NULL
  AND e.deleted_at IS NULL
  AND c.fojas > 0;
