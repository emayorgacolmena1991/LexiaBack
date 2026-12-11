-- Reunión con las abogadas: la etapa Data 2 es "Embargo de valores", no "de bienes".
-- Solo renombra donde aún está el nombre original, para no pisar ediciones del tenant.
UPDATE app.process_stage_def s
SET label = 'Embargo de valores'
FROM app.process_definition pd
WHERE s.process_definition_id = pd.id
  AND pd.case_type = 'ECD'
  AND s.code = 'embargo'
  AND s.label = 'Embargo de bienes';
