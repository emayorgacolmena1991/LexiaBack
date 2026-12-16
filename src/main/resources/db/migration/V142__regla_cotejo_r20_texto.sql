-- Texto de R20 (criterio de la abogada). Idempotente; solo cambia el texto, no activa nada.
UPDATE app.regla_cotejo
SET texto = 'Si hay informe de avalúo y no indica el área y el valor de la construcción, observa que debe completarse. Si no hay avalúo, es un FALTANTE, no esta regla. No confundas el área de terreno con el área de construcción.'
WHERE codigo = 'R20';
