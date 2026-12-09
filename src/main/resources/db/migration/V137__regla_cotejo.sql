-- Fase 6: reglas de cotejo (R01-R17) configurables por tenant. Todas nacen inactivas: Eli las activa
-- tras la revisión de la abogada. decide: IA (van al prompt) | JAVA (controles deterministas en código)
-- | MIXTA (la IA lee y observa su parte; Java calcula la suya). Los textos de MIXTA describen solo
-- la parte que lee la IA. Aplicabilidad: productos contiene el producto del caso O condiciones tiene
-- una condición confirmada del caso; si ambos están vacíos, aplica a todos. severidad_base: HIGH|MEDIUM|LOW.
-- fuente_url: fuente pública consultada en fecha_consulta (2026-12-09).

CREATE TABLE IF NOT EXISTS app.regla_cotejo (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       UUID NOT NULL REFERENCES control.tenant (id),
    codigo          VARCHAR(4) NOT NULL,
    texto           TEXT NOT NULL,
    productos       TEXT[] NOT NULL,
    condiciones     TEXT[],
    severidad_base  VARCHAR(6) NOT NULL,
    canton          VARCHAR(64),
    decide          VARCHAR(8) NOT NULL,
    fuente_url      TEXT,
    fecha_consulta  DATE,
    activa          BOOLEAN NOT NULL DEFAULT FALSE,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_regla_cotejo_codigo UNIQUE (tenant_id, codigo),
    CONSTRAINT ck_regla_cotejo_codigo CHECK (codigo ~ '^R(0[1-9]|1[0-7])$'),
    CONSTRAINT ck_regla_cotejo_decide CHECK (decide IN ('IA', 'JAVA', 'MIXTA')),
    CONSTRAINT ck_regla_cotejo_severidad CHECK (severidad_base IN ('HIGH', 'MEDIUM', 'LOW'))
);

ALTER TABLE app.regla_cotejo ENABLE ROW LEVEL SECURITY;
DROP POLICY IF EXISTS tenant_isolation ON app.regla_cotejo;
CREATE POLICY tenant_isolation ON app.regla_cotejo
    USING (tenant_id = app.current_tenant_id())
    WITH CHECK (tenant_id = app.current_tenant_id());

GRANT SELECT, INSERT, UPDATE, DELETE ON TABLE app.regla_cotejo TO lexia_app;

INSERT INTO app.regla_cotejo (tenant_id, codigo, texto, productos, condiciones, severidad_base, canton, decide, fuente_url, fecha_consulta, activa)
SELECT t.id, v.codigo, v.texto, v.productos, v.condiciones, v.severidad_base, NULL, v.decide, v.fuente_url, DATE '2026-12-09', FALSE
FROM control.tenant t
CROSS JOIN (VALUES
    ('R01', 'Cada documento con vigencia dentro de max_validity_days del requisito (producto + cantón). Guayaquil: historia de dominio 90 días desde su emisión.',
        ARRAY['VIV_HIPOTECADA_BIESS','VIV_TERMINADA_IND','VIV_TERMINADA_PREF','VIV_TERMINADA_SOLID','VIV_TERMINADA_COMPANIA','SUSTITUCION_HIPOTECA','TERRENO_Y_VIVIENDA']::TEXT[], NULL::TEXT[], 'MEDIUM', 'JAVA', 'https://www.rpguayaquil.gob.ec/?page_id=26'),
    ('R02', 'Predial y ficha catastral del año en curso; planilla de servicios y certificado de expensas del mes en curso.',
        ARRAY['VIV_HIPOTECADA_BIESS','VIV_TERMINADA_IND','VIV_TERMINADA_PREF','VIV_TERMINADA_SOLID','VIV_TERMINADA_COMPANIA','SUSTITUCION_HIPOTECA','TERRENO_Y_VIVIENDA']::TEXT[], NULL::TEXT[], 'MEDIUM', 'JAVA', 'https://www.gob.ec/biess/tramites/concesion-prestamos-hipotecarios-vivienda-terminada-vivienda-interes-publico-terreno-otros-bienes-inmuebles-distintos-vivienda'),
    ('R03', 'El vendedor, o el deudor en sustitución, es el último titular inscrito en la historia de dominio, y la escritura antecedente es el título inscrito que lo acredita (fecha de escritura, notaría y fecha de inscripción). Observa si el titular inscrito es otra persona o si el título no consta inscrito.',
        ARRAY['VIV_HIPOTECADA_BIESS','VIV_TERMINADA_IND','VIV_TERMINADA_PREF','VIV_TERMINADA_SOLID','VIV_TERMINADA_COMPANIA','SUSTITUCION_HIPOTECA','TERRENO_Y_VIVIENDA']::TEXT[], NULL::TEXT[], 'HIGH', 'IA', 'https://www.gob.ec/regulaciones/codigo-civil'),
    ('R04', 'Nombres completos y número de identificación de cada compareciente iguales en cédula, papeleta, historia de dominio y escritura antecedente; observa cualquier diferencia de letra o dígito. El sistema verifica el dígito verificador.',
        ARRAY['VIV_HIPOTECADA_BIESS','VIV_TERMINADA_IND','VIV_TERMINADA_PREF','VIV_TERMINADA_SOLID','VIV_TERMINADA_COMPANIA','SUSTITUCION_HIPOTECA','TERRENO_Y_VIVIENDA']::TEXT[], NULL::TEXT[], 'HIGH', 'MIXTA', 'https://www.gob.ec/regulaciones/ley-notarial-2024'),
    ('R05', 'Linderos, área y ubicación del inmueble iguales entre escritura antecedente, historia de dominio, ficha catastral e informe de avalúo. El sistema compara clave catastral y avalúo.',
        ARRAY['VIV_HIPOTECADA_BIESS','VIV_TERMINADA_IND','VIV_TERMINADA_PREF','VIV_TERMINADA_SOLID','VIV_TERMINADA_COMPANIA','SUSTITUCION_HIPOTECA','TERRENO_Y_VIVIENDA']::TEXT[], NULL::TEXT[], 'HIGH', 'MIXTA', 'https://www.biess.fin.ec/files/sala-prensa/comunicados/pliego_8-1.pdf'),
    ('R06', 'Revisa en la historia de dominio hipotecas, prohibiciones de enajenar, embargos, demandas y patrimonio familiar. En VIV_TERMINADA_IND, VIV_TERMINADA_PREF, VIV_TERMINADA_SOLID, VIV_TERMINADA_COMPANIA y TERRENO_Y_VIVIENDA el inmueble debe estar libre; si hay hipoteca, exige minuta de levantamiento del acreedor antes de la nueva escritura. En VIV_HIPOTECADA_BIESS y SUSTITUCION_HIPOTECA solo se admite la hipoteca que se cancela con este crédito; cualquier otro gravamen se observa.',
        ARRAY['VIV_HIPOTECADA_BIESS','VIV_TERMINADA_IND','VIV_TERMINADA_PREF','VIV_TERMINADA_SOLID','VIV_TERMINADA_COMPANIA','SUSTITUCION_HIPOTECA','TERRENO_Y_VIVIENDA']::TEXT[], NULL::TEXT[], 'HIGH', 'IA', 'https://www.biess.fin.ec/files/documentos-de-descarga/prestamo-hipotecario/Anexo%20-%20Adquisici%C3%B3n%20de%20Vivienda%20y%20Sustituci%C3%B3n%20de%20Hipoteca.pdf'),
    ('R07', 'Si el vendedor o deudor es casado o vive en unión de hecho, el inmueble adquirido durante el vínculo se enajena o grava con la comparecencia de ambos cónyuges o convivientes. La unión de hecho se acredita con el acta inscrita en el Registro Civil. Si hay capitulaciones matrimoniales sobre el inmueble, deben estar inscritas en el Registro de la Propiedad para que solo comparezca el cónyuge propietario. Si la sociedad conyugal está disuelta, exige la partida de matrimonio con la marginación de la disolución.',
        ARRAY['VIV_HIPOTECADA_BIESS','VIV_TERMINADA_IND','VIV_TERMINADA_PREF','VIV_TERMINADA_SOLID','VIV_TERMINADA_COMPANIA','SUSTITUCION_HIPOTECA','TERRENO_Y_VIVIENDA']::TEXT[], ARRAY['DISOLUCION_SOCIEDAD_CONYUGAL']::TEXT[], 'HIGH', 'IA', 'https://www.gob.ec/biess/tramites/concesion-prestamos-hipotecarios-vivienda-terminada-vivienda-interes-publico-terreno-otros-bienes-inmuebles-distintos-vivienda'),
    ('R08', 'Propiedad horizontal: escritura de declaratoria inscrita; parqueaderos, bodegas y áreas complementarias individualizados en ella; certificado de expensas sellado del mes en curso; nombramiento del administrador con acta de asamblea o, si no hay administrador, declaración juramentada.',
        ARRAY[]::TEXT[], ARRAY['PROPIEDAD_HORIZONTAL']::TEXT[], 'HIGH', 'IA', 'https://www.biess.fin.ec/files/documentos-de-descarga/prestamo-hipotecario/Anexo%20-%20Adquisici%C3%B3n%20de%20Vivienda%20y%20Sustituci%C3%B3n%20de%20Hipoteca.pdf'),
    ('R09', 'Vendedor compañía: RUC, certificado del 1,5 por mil, patente municipal, escritura de constitución, nombramiento del representante legal inscrito y acta de junta que autoriza la venta. Quien comparece es el representante del nombramiento vigente.',
        ARRAY['VIV_TERMINADA_COMPANIA']::TEXT[], ARRAY['COMPANIA_VENDEDORA']::TEXT[], 'HIGH', 'IA', 'https://www.gob.ec/biess/tramites/concesion-prestamos-hipotecarios-vivienda-terminada-vivienda-interes-publico-terreno-otros-bienes-inmuebles-distintos-vivienda'),
    ('R10', 'Vendedores herederos: posesión efectiva inscrita en el Registro de la Propiedad, formulario 108 del SRI (impuesto a la herencia) de cada heredero, y comparecencia de todos los herederos y del cónyuge o conviviente sobreviviente, o poder de quienes no comparecen.',
        ARRAY[]::TEXT[], ARRAY['HEREDEROS']::TEXT[], 'HIGH', 'IA', 'https://pubhtml5.com/sxci/pdar/LIBRO_SERVICIO_NOTARIAL_EN_EL_ECUADOR_REQUERIMIENTOS_%26_MODELOS/'),
    ('R11', 'Quien comparece por otro presenta un poder otorgado ante notario. Si es poder general, debe facultar expresamente a disponer o gravar bienes. Observa si alguien comparece por otro sin poder, ofreciendo ratificación posterior (art. 1492 del Código Civil). El sistema exige razón de vigencia si el poder tiene más de un año.',
        ARRAY[]::TEXT[], ARRAY['COMPARECE_CON_PODER']::TEXT[], 'HIGH', 'MIXTA', 'https://www.gob.ec/biess/tramites/concesion-prestamos-hipotecarios-vivienda-terminada-vivienda-interes-publico-terreno-otros-bienes-inmuebles-distintos-vivienda'),
    ('R12', 'El acceso al inmueble es por vía pública; si las escrituras muestran acceso a través de otra propiedad, debe constar una servidumbre de paso inscrita. El sistema verifica la superficie: hasta 5.000 m2 en zona urbana o 10.000 m2 en zona rural.',
        ARRAY['VIV_HIPOTECADA_BIESS','VIV_TERMINADA_IND','VIV_TERMINADA_PREF','VIV_TERMINADA_SOLID','VIV_TERMINADA_COMPANIA','SUSTITUCION_HIPOTECA','TERRENO_Y_VIVIENDA']::TEXT[], NULL::TEXT[], 'HIGH', 'MIXTA', 'https://www.biess.fin.ec/files/documentos-de-descarga/prestamo-hipotecario/Anexo%20-%20Adquisici%C3%B3n%20de%20Vivienda%20y%20Sustituci%C3%B3n%20de%20Hipoteca.pdf'),
    ('R13', 'Vivienda hipotecada: la hipoteca inscrita es a favor de una entidad financiera supervisada (no de una persona natural); hay liquidación del saldo emitida por ese acreedor y minuta de levantamiento firmada por su representante, con nombramiento o poder especial y RUC. El acreedor y la hipoteca coinciden con los inscritos en la historia de dominio.',
        ARRAY['VIV_HIPOTECADA_BIESS']::TEXT[], NULL::TEXT[], 'HIGH', 'IA', 'https://www.biess.fin.ec/files/documentos-de-descarga/prestamo-hipotecario/Anexo%20-%20Adquisici%C3%B3n%20de%20Vivienda%20y%20Sustituci%C3%B3n%20de%20Hipoteca.pdf'),
    ('R14', 'Sustitución: liquidación del saldo emitida por la entidad financiera acreedora de la hipoteca inscrita, sin cuotas vencidas ni dividendos en mora; no hay otros gravámenes. El sistema verifica que el avalúo sea al menos el 125 % del saldo.',
        ARRAY['SUSTITUCION_HIPOTECA']::TEXT[], NULL::TEXT[], 'HIGH', 'MIXTA', 'https://www.biess.fin.ec/files/documentos-de-descarga/prestamo-hipotecario/5_anexo_solicitud_sustitucion_hipoteca_desde_30-12-2023.pdf'),
    ('R15', 'Vivienda preferencial: debe ser la vivienda única del comprador y tener más de un dormitorio; observa si el expediente muestra otra vivienda a nombre del comprador. El sistema verifica avalúo ≤ 228,42 SBU.',
        ARRAY['VIV_TERMINADA_PREF']::TEXT[], NULL::TEXT[], 'HIGH', 'MIXTA', 'https://www.biess.fin.ec/files/documentos-de-descarga/prestamo-hipotecario/Anexo%20-%20Adquisici%C3%B3n%20de%20Vivienda%20y%20Sustituci%C3%B3n%20de%20Hipoteca.pdf'),
    ('R16', 'Modalidad solidaria: cada deudor solidario (puede ser el cónyuge o conviviente) comparece con cédula, papeleta y estado civil; a quien sea casado o viva en unión de hecho se le aplica R07.',
        ARRAY['VIV_TERMINADA_SOLID']::TEXT[], NULL::TEXT[], 'MEDIUM', 'IA', 'https://www.biess.fin.ec/files/documentos-de-descarga/prestamo-hipotecario/5_anexo_solicitud_sustitucion_hipoteca_desde_30-12-2023.pdf'),
    ('R17', 'Si los documentos muestran que vendedor y comprador son padres e hijos (partidas de nacimiento u otra prueba expresa; no lo deduzcas solo por los apellidos), indica que antes de la escritura se requiere el pago en el SRI del impuesto a la donación presunta.',
        ARRAY['VIV_HIPOTECADA_BIESS','VIV_TERMINADA_IND','VIV_TERMINADA_PREF','VIV_TERMINADA_SOLID','VIV_TERMINADA_COMPANIA','SUSTITUCION_HIPOTECA','TERRENO_Y_VIVIENDA']::TEXT[], NULL::TEXT[], 'LOW', 'IA','https://pubhtml5.com/sxci/pdar/LIBRO_SERVICIO_NOTARIAL_EN_EL_ECUADOR_REQUERIMIENTOS_%26_MODELOS/')
) AS v(codigo, texto, productos, condiciones, severidad_base, decide, fuente_url)
ON CONFLICT (tenant_id, codigo) DO NOTHING;

-- HISTORIA_DOMINIO en Guayaquil: 90 días (Registro de la Propiedad de Guayaquil). RequisitosService
-- prioriza la fila del cantón sobre ALL (especificidad). Copia cada fila ALL de HISTORIA_DOMINIO
-- (condición incluida) y cambia solo el cantón y los días. Idempotente.
INSERT INTO app.document_requirement (
    tenant_id, product_code, document_type_code, is_mandatory, max_validity_days, canton, description,
    sort_order, condicion, por_persona, rol_persona, esencial)
SELECT r.tenant_id, r.product_code, r.document_type_code, r.is_mandatory, 90, 'GUAYAQUIL', r.description,
       r.sort_order, r.condicion, r.por_persona, r.rol_persona, r.esencial
FROM app.document_requirement r
WHERE r.document_type_code = 'HISTORIA_DOMINIO' AND r.canton = 'ALL'
ON CONFLICT DO NOTHING;

-- Alta de tenant: copia de reglas de cotejo inactivas del tenant maestro. Se llama desde
-- PlatformTenantService después de app.seed_tenant_masters, en la misma transacción. No reemplaza
-- seed_tenant_masters (V113/V122). Ignora las reglas que el tenant ya tiene.
CREATE OR REPLACE FUNCTION app.seed_regla_cotejo(p_target uuid)
RETURNS integer
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = app, control, pg_temp
AS $$
DECLARE
    v_source uuid := 'b1000000-0000-7000-8000-000000000001';
    v_inserted integer := 0;
BEGIN
    IF p_target IS NULL OR p_target = v_source THEN
        RETURN 0;
    END IF;
    IF NOT EXISTS (
        SELECT 1 FROM control.tenant
        WHERE id = p_target AND deleted_at IS NULL AND tenant_kind IN ('LEGAL_FIRM', 'NOTARY')
    ) THEN
        RETURN 0;
    END IF;

    INSERT INTO app.regla_cotejo (
        tenant_id, codigo, texto, productos, condiciones, severidad_base, canton, decide, fuente_url,
        fecha_consulta, activa)
    SELECT p_target, r.codigo, r.texto, r.productos, r.condiciones, r.severidad_base, r.canton,
           r.decide, r.fuente_url, r.fecha_consulta, FALSE
    FROM app.regla_cotejo r
    WHERE r.tenant_id = v_source
    ON CONFLICT (tenant_id, codigo) DO NOTHING;
    GET DIAGNOSTICS v_inserted = ROW_COUNT;

    RETURN v_inserted;
END;
$$;

REVOKE ALL ON FUNCTION app.seed_regla_cotejo(uuid) FROM PUBLIC;
GRANT EXECUTE ON FUNCTION app.seed_regla_cotejo(uuid) TO lexia_app;
