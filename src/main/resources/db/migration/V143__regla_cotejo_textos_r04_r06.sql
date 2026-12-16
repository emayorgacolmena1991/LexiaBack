-- Textos de R04 (severidad según el documento) y R06 (gravámenes cancelados). Idempotente; solo
-- cambia el texto, no activa ni desactiva reglas. app.seed_regla_cotejo copia del tenant fuente
-- (b1000000-…), así que los tenants nuevos reciben estos textos sin cambiar la función.

DO $$
DECLARE
    v_visibles integer;
BEGIN
    SELECT count(*) INTO v_visibles FROM app.regla_cotejo WHERE codigo IN ('R04', 'R06');
    IF v_visibles = 0 THEN
        RAISE WARNING 'V143: el rol de migración no ve filas R04/R06 en app.regla_cotejo (RLS); textos no aplicados';
    END IF;
END $$;

UPDATE app.regla_cotejo
SET texto = texto || ' Una diferencia de un dígito en un documento no registral (avalúo, certificado municipal) es MEDIUM con requiereRevision; en la cédula, la historia de dominio o la escritura es HIGH.'
WHERE codigo = 'R04'
  AND texto NOT LIKE '%no registral (avalúo, certificado municipal)%';

UPDATE app.regla_cotejo
SET texto = texto || ' Observa solo gravámenes vigentes; uno que consta cancelado con su inscripción de cancelación no se observa, se menciona en verificado.'
WHERE codigo = 'R06'
  AND texto NOT LIKE '%Observa solo gravámenes vigentes%';
