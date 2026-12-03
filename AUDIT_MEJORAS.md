## 0.1 Tablas

No hay Material ni PrimeNG. Las grillas de datos son Tabulator, dentro de `lex-data-grid` (`data-grid.component.ts:6` y `:84`) o, en la ingesta, una segunda instancia propia (`ingesta-filas-grid.component.ts:14`). El resto son `<table>` HTML copiadas, sin componente común.

`escrituracion.page.html:238` — `/escrituracion`. Componente `lex-data-grid`. Columnas: selección (40), acciones (52), código (156), NIP (140), último estatus (200), cliente (220), etapa (200), estado (170), atención (176), responsable (198), vencimiento (130). Esas anchuras fijas suman 1.682 px (`escrituracion.page.ts:190-270`). El scroll sale de `.tabulator-tableholder { overflow-x: auto }` (`escrituracion.page.scss:209`).

`escrituracion-ingesta.page.html` — `/escrituracion/ingesta`. La grilla de filas no es `lex-data-grid`: es `ingesta-filas-grid` (Tabulator aparte). Columnas con ancho fijo: # 44, acciones 112, código 148, producto 220, cantón 128, archivos 200, OCR 200 (`ingesta-filas-grid.component.ts:164-223`). Suman 1.052 px. El contenedor es `.grid-body { overflow-x: auto }` (`escrituracion-ingesta.page.scss:889-890`).

`escrituracion-ingesta.page.html:288` — Modal «Clasificar documentos». `<table>` propia, columnas Archivo y Tipo. Sin `min-width` ni `overflow-x` en esa tabla. El scroll horizontal de la página, si aparece, es el de la grilla de arriba.

`escrituracion-ingesta.page.scss:1130` — La barra de requisitos (no es tabla) es `overflow-x: auto` con `flex-wrap: nowrap`.

`escrituracion-ingesta-lotes.page.html:72` — `/escrituracion/ingesta/lotes`. Mismo `lex-data-grid`. Columnas: acciones 52, referencia (mín. 148), fecha 148, producto (mín. 140), cantón (mín. 110), expedientes 112, semáforo (mín. 130), estado 150 (`escrituracion-ingesta-lotes.page.ts:51-104`). El scroll es el `overflow-x: auto` de Tabulator.

`escrituracion-lote-detalle.page.html:89` — Detalle de lote. Mismo `lex-data-grid`. Columnas: acciones 52, código (mín. 140), cliente (mín. 180), producto/cantón (mín. 160), PDFs 88, semáforo 120, observación (mín. 160) (`escrituracion-lote-detalle.page.ts:67-127`). Mismo scroll de Tabulator.

`escrituracion-lote-expediente.page.html:83-94` — «Documentos adjuntos y OCR». Mismo `lex-data-grid`, `layout="fitColumns"`. Columnas: acciones 52, archivo (mín. 200), tipo (mín. 140), legibilidad 110, confianza 96, semáforo 110 (`escrituracion-lote-expediente.page.ts:196-242`). Esas mínimas suman 708 px; por debajo de ese ancho el holder de Tabulator hace scroll.

`expediente-workspace.page.html:501` — En la ficha del expediente la tabla de documentos es otra: `<table class="doc-table">`, columnas documento, tipo, versión, estado, origen, procesamiento y acciones. `.doc-table { min-width: 1040px }` y `.doc-table-wrap { overflow-x: auto }` (`expediente-workspace.page.scss:1964-1972`). No es la grilla del lote.

Comparten `lex-data-grid`: bandeja de escrituración, lotes, detalle de lote, documentos del expediente de lote, bandeja de expedientes (`expedientes.page.html:253`), administración (`administracion.page.html:203`) y tenants (`admin-platform-tenants.page.html:265`). `ingesta-filas-grid` copia el arranque de Tabulator y no usa ese componente.

Tablas HTML copiadas, cada una con su clase: carta (`carta-financiamiento.component.ts:58`), ficha (`exp-table` `:363`, `compact-table` `:700`, `val-table` `:765`), coactivas (`coa-table`, `imp-table`, `xp-table`), notaría (`history-table`), dashboard (`work-table`, `min-width: 680px`, `dashboard.page.scss:155-156`), admin de proceso (`stage-subpanel__table`, `gate-matrix`, `doc-table`, `general-history__table`), catálogos (`items-table`), auditoría (`audit-table`), reglas (`data-table`), integraciones (`connectors-table`), analítica (`cycle-table`, `overflow-x: auto` en `analitica.page.scss:12`), matriz de entidad (`matriz-entidad.component.html:40`). El demo `organisms.ts:8` es otra `<table>` y no se usa en esas rutas.

## 0.2 Secuencial y masivo

Siguen separados. El masivo encola `app.jobs` y el worker los corre. El secuencial llama los mismos servicios por HTTP desde el wizard.

| Paso | Secuencial | Masivo |
|---|---|---|
| Pantalla | `nuevo-expediente.page.ts` | `escrituracion-ingesta.page.ts`, lotes en `escrituracion-ingesta-lotes.page.ts` |
| Carga | `EscrituracionAbogadoController` + carga de documentos del wizard | `POST /api/v1/ingesta-escrituracion/batch` y `/{batchId}/upload` (`IngestaMasivaEscrituracionController.java:70-76`) |
| Clasificación | El usuario elige tipo en el paso 2 (`nuevo-expediente.page.ts:1438`) | Modal de la ingesta y, tras el OCR, `ClasificacionDocumentoService.clasificar` en modo `ASIGNAR` (`IngestaMasivaEscrituracionService.java:1216-1217`) |
| OCR | Azure por archivo, texto a `documento_texto_ocr` | `POST /{batchId}/ejecutar-ocr` encola `PROCESAR_DOCUMENTO` (`:98`, `:1147`). Un job por archivo |
| Cotejo / estudio | `POST /expedientes/{id}/escrituracion/analizar-ia` (`EscrituracionAbogadoController.java:217`) | `POST /{batchId}/process-ia` encola `PROCESAR_IA_EXPEDIENTE` (`:153`, `:841`). No arranca solo al terminar el OCR |
| Minutas | `POST .../minutas/{tipo}/generar-borrador` (`:244`) | Botón por fila en la ingesta (`escrituracion-ingesta.page.html:254-259`). Mismo `MinutaGenerationService` |

`IngestaMasivaEscrituracionService.java:90` — El masivo reutiliza borrador, promoción, carga, Azure y `analizar-ia`. No tiene una segunda implementación del estudio ni de la minuta.

Difiere el catálogo que ve el selector. El secuencial arma las opciones con `catalogoTipos`: etiqueta del `DOC_TYPE` (`RequisitosService.java:311-329`, `CargaDocumentoService.java:307`). `CEDULA` está etiquetada «Cédula de Identidad / Ciudadanía» (`V40__act_requirement_matrix.sql:8`). El masivo arma el modal con `detalle.requisitos` y usa `description` como nombre (`escrituracion-ingesta.page.ts:713-714` y `:1253`). En sustitución esa fila dice «Cédula deudor» (`V43__escrituracion_abogado_biess.sql:250`). Las otras descripciones del mismo código: «Cédula solicitante y vendedor», «Cédula comprador y vendedor», «Cédulas compradores y vendedores», «Cédula comprador / RL», «Cédula» (`V43:220-255`).

`selector-tipo.component.ts:21-22` — Los dos selectores agregan «Otro (especificar)». No viene del catálogo.

`escrituracion-ingesta.page.html:295-298` — Si el tipo guardado es `OTRO` y hay descripción, el modal pinta «Otro: {descripcion}». Si no, pinta «Sugerido: {código}». «OTRO: cedula comprador» es esa rama: código `OTRO` más texto libre, no el código `CEDULA`.

`ingesta-tipo-archivo.util.ts:14-19` — La sugerencia por nombre de archivo busca el código `CEDULA` dentro de los requisitos del producto. Si el código no está en esa lista, no lo asigna.

`ClasificacionDocumentoService.java:285-287` — Después del OCR, el modelo debe devolver un código de `tiposPermitidos`. Cualquier otro texto, incluida una etiqueta, queda en `OTRO`. El clasificador no guarda el texto original como descripción.

## 0.3 Flujo del LLM

`ClaudeAnalysisService.java:109` — El modelo por defecto es el primero de `anthropic.models` (`claude-sonnet-5`, luego `claude-haiku-4-5-20251001`). La clasificación usa `lexia.clasificacion.modelo` o, si viene vacío, ese primero (`:116-119`). El cuerpo no lleva PDF: lleva el texto OCR. Azure es quien lee los bytes, antes de estas llamadas.

Orden en el masivo, por expediente:

1. Un job `PROCESAR_DOCUMENTO` por archivo. Dentro: Azure y, si hay texto, una llamada de clasificación (`:1194-1217`). Esas llamadas van en paralelo hasta `lexia.ingesta.worker.hilos` (default 5, `IngestaWorkerExecutorConfig.java:23`).
2. La clasificación manda solo el texto recortado, `max_tokens` 128 (`ClaudeAnalysisService.java:284-302`).
3. `POST process-ia` encola un job por expediente. `analizarExpedienteConPromptProducto` hace una llamada `procesarExpedienteCompleto` (`IngestaMasivaEscrituracionService.java:1515-1517`). Los expedientes del lote comparten el mismo pool de 5 hilos. Dentro de un expediente la llamada es una, no una por documento.
4. El system prompt es el del producto más `REGLAS_SALIDA` (`ClaudeAnalysisService.java:316-318`, `ProcesarExpedienteCompletoPayload.java:21-34`). El user message es el OCR marcado, recortado a 120.000 caracteres, y `max_tokens` 8.192 (`:1154-1186`). El schema exige `documentosExtraidos`, `datosConsolidados` y `dictamen` (`:1159-1162`).
5. La minuta no entra en ese job. Cada «Generar» llama `extraerMinutaVivienda` una vez por plantilla, también con texto OCR (`:378-398`).

En el secuencial el orden lo marca el wizard: OCR por archivo, luego una llamada de `analizar-ia` con el mismo payload, y la extracción de minuta solo al generar. La clasificación automática del masivo no corre en el paso 2.

`app.ia_log_consumo` tiene `tiempo_respuesta_ms` y `etapa` (`V73__jobs_cache_ia.sql:39-48`, `V77__ia_log_etapa.sql:1`). No hay un `INSERT` a esa tabla en el Java del repo. `app.jobs` no guarda duración. Lo que sí se persiste es `ingesta_item.detalle`: `inicioMs`, `iaInicioMs` y `duracionMs` (`IngestaMasivaEscrituracionService.java:1502-1536`). `LOTE-ESCR-25EC2F44` es el UUID del lote que empieza por `25ec2f44` (`escrituracion-ingesta-lotes.page.ts:215`). No está en logs locales. No corrí la base.

```sql
SELECT i.orden, i.estado,
       (i.detalle->>'inicioMs')::bigint AS inicio_ms,
       (i.detalle->>'iaInicioMs')::bigint AS ia_inicio_ms,
       (i.detalle->>'duracionMs')::bigint AS duracion_ms
FROM app.ingesta_item i
WHERE i.lote_id::text ILIKE '25ec2f44%'
ORDER BY i.orden;

SELECT l.id, count(*) AS expedientes,
       percentile_cont(0.5) WITHIN GROUP (ORDER BY (i.detalle->>'duracionMs')::bigint) AS mediana_ms,
       max((i.detalle->>'duracionMs')::bigint) AS max_ms
FROM app.ingesta_lote l
JOIN app.ingesta_item i ON i.lote_id = l.id
GROUP BY l.id
HAVING count(*) = 5
ORDER BY max(l.created_at) DESC
LIMIT 5;
```

## 0.4 Plantillas

`minuta-preview.page.ts:373` — `{{COMPLETAR_*}}` no está en ningún `.docx`. Es el placeholder del input cuando el canónico queda `nodata`. En el Word, ese hueco se escribe vacío (`DocxMinutaRenderer.java:302-312`).

`MinutaTagAliases.java:27-120` — Minuta y contrato del mismo producto usan nombres distintos para el mismo canónico. El render copia el canónico al tag de cada archivo.

| Plantilla | Tags | De dónde sale el canónico |
|---|---|---|
| Hipotecada minuta, 52 tags | `nombre_comprador`, `estado_civil_comprador`, `profesion_deudor`, `direccion_comprador`, `telefono_comprador`, `correo_comprador`, `ciudad_comparecientes`, `nombre_deudor`, `estado_civil_deudor`, `representacion_sociedad_conyugal_deudor`, `ciudad_domicilio_hipoteca` | Alias de `nombre_conyuge_1`, `estado_civil`, `profesion_conyuge_1`, `direccion_deudor`, `telefono_deudor`, `correo_deudor`, `canton_domicilio` |
| | `nombre_vendedor`, `estado_civil_vendedor`, `direccion_vendedor`, `telefono_vendedor`, `correo_vendedor` | Comparecientes, salvo teléfono, correo y dirección |
| | `fecha_escritura_adquisicion`, `notario_adquisicion`, `fecha_inscripcion_adquisicion`, `canton_registro_adquisicion`, `canton_municipio_tributos`, `descripcion_inmuebles_hipotecados` | Alias de antecedente, `canton_inmueble` y descripción |
| | `precio_venta_numeral`, `precio_venta_literal`, `detalle_forma_pago` | Precio del expediente |
| | `celular_vendedor`, `celular_comprador`, `linderos_generales_*`, `superficie_general`, `detalles_linderos_especificos_completos`, `descripcion_inmueble_general`, bloque PH, antecedente tres, `nombre_adquirente_anterior` | Sin alias y sin comparecientes. Solo la extracción al generar |
| Hipotecada contrato, 18 tags | `nombre_deudor_1`, `cedula_deudor_1`, `nombre_deudor_2`, `cedula_deudor_2`, `estado_civil_deudores`, `profesion_deudores`, `domicilio_deudor`, `nombre_vendedores`, `monto_prestamo_numero`, `plazo_meses`, `banco_hipoteca_anterior` | Los mismos canónicos de la minuta, con otro nombre. `monto_prestamo_letras` se calcula. `telefono_deudor` y `correo_deudor` coinciden en el nombre |
| Terminada IND y solidaria | Los dos productos usan el mismo par de archivos (`MinutaTemplateCatalog.java:11-13`) | |
| Minuta, 73 tags | `nombre_vendedor_1`, `cedula_vendedor_1`, `celular_vendedores`, `email_vendedores`, `direccion_vendedores`, `nombre_comprador_1`, `celular_compradores`, `email_compradores`, `codigo_catastral`, `alicuota_inmueble`, `precio_compraventa_*` | Alias. Teléfono y correo de la minuta no se llaman como en el contrato |
| Contrato, 23 tags | `nombre_deudor_1`, `telefono_deudores`, `correo_deudores`, `direccion_deudores`, `monto_prestamo_numeral`, `monto_prestamo_literal`, `plazo_meses`, `nombres_deudores_completo` | Mismo dato que `nombre_conyuge_1`, `telefono_deudor`, `correo_deudor`, `direccion_deudor`, `monto_prestamo`, `plazo_credito`, `nombre_afiliado` |
| | `?tiene_comprador_2`, `?un_solo_comprador` | Secciones poi-tl, no son campos |
| Terreno minuta, 50, y preferencial minuta, 45 | Canónicos: personas, linderos, áreas, antecedente, precio, apoderado | Comparecientes, precio, BIESS y extracción. La preferencial no trae `area_*` ni `alicuota` |
| Terreno y preferencial contrato, 21 tags iguales en los dos archivos | `nombre_conyuge_1`, `monto_prestamo`, `telefono_deudor` y el resto en canónico | Mismos nombres que su minuta en las personas y el crédito |
| Sustitución minuta, 18 | Canónicos de personas, linderos y descripción | Comparecientes y extracción |
| Sustitución contrato, 17 | `nombre_conyuge_1`, `monto_prestamo`, `institucion_financiera_original`, `direccion_deudor`, `telefono_deudor` | Mismos nombres que la minuta donde coinciden. La institución no está en la minuta |
| Carta, 15 | `vendedores_identificacion`, `compradores_identificacion`, `plusvalia_*`, `alcabalas_*`, `obras_*`, `nip`, `fecha_carta`, `firmas_*` | Comparecientes, NIP del caso y pagadores de `legal_case`. No pasa por `toTemplateMap` |