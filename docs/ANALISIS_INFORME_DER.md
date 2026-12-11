# Análisis: informe mensual al DER desde el análisis de IA

Estado: análisis, sin cambios de código ni migraciones. Fecha: 2026-12-03.
Fuentes: `INFORME MENSUAL MBODERO Y ASOCIADOS.xlsx` (Descargas), LexiaBack en la rama
`feat/coactivas-ajustes-reunion` (con cambios sin commitear), LexiaFrom en la misma rama,
`informacion/flujo_coactivas.md`, `informacion/PLAN_MODULO_COACTIVAS.md`,
`mapa-escrituracion-coactivas.md`, `docs/coactivas-actuaciones.md`, `docs/REGLAS-DESARROLLO.md`.

El Excel tiene nombres y cédulas reales. Aquí solo hay nombres de columna y conteos.

---

## 0. Lo que hay que saber antes de leer la tabla

1. **Ya existe un endpoint del informe.** `GET /api/v1/coactivas/reportes/matriz` y
   `/matriz/vista` (`coactivas/reportes/CoactivaMatrizController.java:37`) generan `BASE GENERAL`
   sobre la plantilla `src/main/resources/templates/coactivas/matriz/INFORME_MENSUAL.xlsx`.
   Llena 13 de las 43 columnas desde la BD y pone `NO` en el resto de K–AP
   (`CoactivaMatrizExcel.java:135-158`). El front ya lo usa desde la bandeja
   (`LexiaFrom/src/app/core/coactivas/coactivas.service.ts:110`).
   ~~Todo esto está sin commitear~~ (al 07/12 ya está commiteado: `25221ac`, `6ee065e`).
   La propuesta debe extender eso, no crear un segundo informe.
2. **Paso 1 (hecho):** B, M, AM, AN y AO salen de `datos_extraidos` del diagnóstico vigente,
   cargado en lote (`CoactivaAnalisisRepository.vigentesDe`, una consulta `DISTINCT ON`), marcados
   como sugerencia de IA. El resto sigue leyendo solo tablas.
3. **El JSON de la IA no sirve tal cual para el informe:**
   - `datos_extraidos` es plano, un valor por clave, pensado para llenar plantillas
     (`CoactivaDiagnosticoParser.java:79-116`). Un expediente con 3 oficios o 2 boletas
     no cabe.
   - Las fechas vienen "tal como constan en el documento" (texto libre,
     `CoactivaDiagnosticoParser.java:159`).
   - Ningún dato trae foja ni extracto. Solo la etapa trae evidencia.
   - Al unir bloques de un mismo PDF gana el primer valor (`CoactivaExpedienteAnalisisWorker.java:848-866`);
     al unir archivos gana el último archivo (`CoactivaDiagnosticoMerge.java:171-177`).
   - `hitos_acumulados[].fecha_hito` se escribe siempre `null` (`CoactivaDiagnosticoMerge.java:221-226`).
   - Los números de oficio se piden "solo el número, sin texto" (`CoactivaDiagnosticoParser.java:127`):
     se pierde el código completo (`0003-2026-MXBM-SB-BANECUADOR B.P.`).
4. **La validación de piezas no extrae datos.** Devuelve `estado`, `confianza`,
   `razon_rechazo`, `checklist_cumplido` (`CoactivaIaResultadoParser.java:28-37`).
5. **No hay entidad de oficios.** El PLAN la diseñó (`coactiva_secuencia_oficio`,
   `coactiva_oficio`, `coactiva_oficio_expediente`, `PLAN_MODULO_COACTIVAS.md:196-202`) pero no
   existe ninguna migración con esas tablas.
6. **Las medidas cautelares solo se pueden registrar con etapa verificada `EMBARGO`**
   (`CoactivaActuacionService.java:315-320`). La providencia de medidas ocurre en la etapa
   `MEDIDAS_CAUTELARES`, así que la columna O del informe casi nunca tendrá dato. Parece un error
   de regla; hay que confirmarlo.
7. **`fecha_ultima_actuacion` es la fecha en que Lexia generó un documento**, no la del
   expediente físico (`CoactivaActuacionService.java:176,263`, `CoactivaGenerationService.java:277`).
8. **Las notificaciones admiten `fuente = 'IA'`** (`V50__coactivas_nucleo.sql:269`), pero solo se
   crean como `MANUAL` (`CoactivaExpedienteService.java:534-563`).

---

## 1. El Excel

Pestañas reales (los nombres no coinciden exactamente con "MANTA" y "PORTOVIEJO"):

| Pestaña | Cabecera | Filas | Qué es |
|---|---|---|---|
| `BASE GENERAL` | Filas 1-3 (celdas combinadas en 1-2), nombres en la fila 3 | 843 | Una fila por juicio |
| `BUSCAR X MANTA` | Fila 3 | 33 | Oficios SB/SEPS por operación (9 columnas) |
| `PORTOVIEJO ` (con espacio) | Fila 1 | 31 | Igual, con columna de coactivado y fecha de última actuación |

Hallazgos de los datos:

- **De 843 filas, solo 281 tienen datos de K en adelante**: las del SAE M. Bodero. Las otras 562
  son juicios de otros 2 SAE y solo traen A–J. Todo el bloque de 281 tiene la columna H llena.
- Valores de relleno además de fechas: `NO`, `NO ASIGNADOS` (7 filas), `NO NOTIFICADO`/`NO NOTIFICADA`,
  `N/E`.
- Las fechas se mezclan: celda de fecha y texto (`4 DE ENERO DE 2023`, `27/10/2022 - 28/10/2022`).
  La columna N tiene 134 textos de 201 con dato (rangos de dos boletas).
- Un mismo oficio cubre varios juicios: SB hasta 20, SEPS hasta 20, ANT hasta 4. Registro de la
  Propiedad: siempre 1 juicio por oficio. 2 oficios SB y 1 SEPS tienen **más de un nº de trámite**
  según el juicio.
- La numeración de oficios tiene varios formatos (`…-MXBM-…`, `…-ACZP-…`, `…-AECZ4P-…`,
  `…-FC-ACSDZP-…`): incluye oficios de SAE anteriores. Hay espacios sueltos y letras cirílicas
  (`В`, `Р`) que parecen latinas. Para unir oficio con juicio hay que normalizar.
- En las 281 filas: avalúo, remate, embargo de bienes y suspensión están todos en `NO`.
  Convenio: 2 filas. Valores recuperados: 1 fila.

### Las 43 columnas de BASE GENERAL

Bloques de la fila 1-2: A–H `DETALLE`; I sola; J–AK `FASE DE APREMIO` (J–L generalidades,
M auto de pago/OPI, N notificación, O–AC medidas cautelares, AD–AE embargo, AF–AH avalúo,
AI–AK remate); AL–AP `CONVENIO DE PAGO`; AQ `OBSERVACIONES`.

"Con dato" = valores útiles en las 281 filas del SAE; "NO" = celdas en `NO`.

| Col | Nombre | Con dato | NO |
|---|---|---|---|
| A | OPERACIÓN | 281 | 0 |
| B | ZONAL | 281 | 0 |
| C | OFICINA | 281 | 0 |
| D | UNIDAD DE EJECUCIÓN COACTIVA | 281 | 0 |
| E | CLIENTE | 281 | 0 |
| F | DELEGADO | 281 | 0 |
| G | ABOGADO SECRETARIO EXTERNO | 281 | 0 |
| H | FECHA DECLARATORIA PLAZO VENCIDO | 281 | 0 |
| I | VALORES RECUPERADOS | 1 | 0 (vacío) |
| J | NRO. DE JUICIO | 281 | 0 |
| K | ETAPA PROCESAL | 274 | 0 (+7 NO ASIGNADOS) |
| L | FECHA ÚLTIMA ACTUACIÓN ADMINISTRATIVA | 274 | 0 |
| M | FECHA DE AUTO DE PAGO/ORDEN DE PAGO INMEDIATO | 274 | 0 |
| N | FECHA CITACION/NOTIFICACION | 201 | 26 (+52 NO NOTIFICADO/NO ASIGNADOS) |
| O | FECHA DE PROVIDENCIA DE MEDIDAS CAUTELARES | 165 | 106 |
| P | NRO DE OFICIO DE SOLICITUD DE RETENCIONES ANTE LA SB | 176 | 95 |
| Q | FECHA DE ENVIO DE OFICIO … SB | 176 | 95 |
| R | NÚMERO DE TRÁMITE (SB) | 172 | 100 |
| S | NRO DE OFICIO DE SOLICITUD DE RETENCIONES ANTE LA SEPS | 158 | 114 |
| T | FECHA DE ENVIO DE OFICIO … SEPS | 151 | 120 |
| U | NÚMERO DE TRÁMITE (SEPS) | 148 | 122 |
| V | NRO DE OFICIO … ANTE LA ANT, EMOV, ATM, CTE, etc. | 61 | 211 |
| W | FECHA ENVÍO DE OFICIO … ANT, EMOV, ATM, CTE | 58 | 214 |
| X | NRO. OFICIO RECIBIDO (RESPUESTA … ANT, EMOV, ATM, CTE) | 1 | 271 |
| Y | FECHA RESPUESTA … ANT, EMOV, ATM, CTE | 1 | 271 |
| Z | NRO. OFICIO DE SOLICITUD DE GRAVAMEN AL REGISTRO DE LA PROPIEDAD | 93 | 179 |
| AA | FECHA ENVÍO DE OFICIO … REGISTRO DE LA PROPIEDAD | 91 | 180 |
| AB | NRO. OFICIO RECIBIDO (RESPUESTA … RP) | 74 | 198 |
| AC | FECHA RESPUESTA … REGISTRO DE LA PROPIEDAD | 71 | 201 |
| AD | FECHA DE ACTA DE EMBARGO DE BIEN MUEBLE/INMUEBLE | 0 | 281 |
| AE | FECHA INSCRIPCIÓN DE EMBARGO EN EL REGISTRO DE LA PROPIEDAD | 0 | 281 |
| AF | FECHA AVALUO DE BIEN | 0 | 281 |
| AG | VALOR AVALUO | 0 | 281 |
| AH | DESCRIPCION DE BIEN | 0 | 281 |
| AI | SEÑALAMIENTO DE REMATE (PRIMERO/SEGUNDO/TERCERO) | 0 | 281 |
| AJ | FECHA AVISO DE REMATE | 0 | 281 |
| AK | SI HUBIERON POSTORES | 0 | 281 |
| AL | CONVENIO DE PAGO (SI/NO) | 2 (SI) | 279 |
| AM | FECHA DE SUSCRIPCIÓN DEL CONVENIO DE PAGO | 2 | 279 |
| AN | NRO. DE RESOLUCIÓN DE APROBACIÓN DE CONVENIO DE PAGO | 2 | 279 |
| AO | NRO. DE CUOTAS APROBADAS | 2 | 279 |
| AP | FECHA DE PROVIDENCIA DE SUSPENSIÓN DE PROCESO COACTIVO | 0 | 281 |
| AQ | (sin nombre en la fila 3; bloque OBSERVACIONES) | 0 | 0 (vacío) |

La plantilla de Lexia agrega dos columnas que el Excel del banco no tiene: AR `ETAPA PROCESAL
ANTERIOR` y AS `FECHA DE CAMBIO DE ETAPA`, además de la hoja `INTERVINIENTES`.

---

## 2. Mapeo columna por columna

Fuente: **(a)** campo que ya existe en BD · **(b)** la IA ya lo extrae en `coactiva_analisis` ·
**(c)** la IA no lo extrae pero está en el PDF · **(d)** no está en los PDF (COVIS, portal SB/SEPS,
Quipux, manual) · **(e)** se calcula. Pueden aplicar varias; la primera es la que propongo usar.

"Matriz hoy" = qué hace el endpoint tras el **Paso 1** (sin migraciones). "IA" = sale de
`datos_extraidos` del diagnóstico vigente (último `coactiva_analisis` ANALIZADO), con relleno amarillo y
comentario "Sugerido por IA, sin confirmar" en el Excel y `origen: IA` en `/matriz/vista`. Si el dato
existe en BD, gana BD.

| Col | Fuente | Tabla/campo o clave JSON | Pieza del expediente | Matriz hoy |
|---|---|---|---|---|
| A Operación | a, b | `coactiva_expediente.nro_operacion` (desde acta) · `datos_extraidos.numero_operacion` | Pagaré, liquidación, OPI | Sí |
| B Zonal | d, b | No se guarda. El acta lo parsea (`ActaTableParser.java:385`) y lo descarta · `datos_extraidos.numero_zona` | Encabezado de providencias | IA: `ZONAL <n>` desde `numero_zona`. **Pendiente:** lo correcto es guardar la zonal por oficina (`coactiva_oficina.zonal`, migración pendiente) |
| C Oficina | a | `coactiva_expediente.oficina_codigo` → `coactiva_oficina.nombre` | Acta de entrega | Sí |
| D UEC | a | `coactiva_acta.uec_nombre` vía `acta_entrega_id` (vacío si el expediente no vino de un acta) | Acta de entrega | Sí |
| E Cliente | a, b | `coactiva_participante` rol `DEUDOR` · `nombre_deudor_principal_1` | Pagaré, OPI | Sí |
| F Delegado | a, b | `coactiva_delegado.nombre` vía `delegado_id` · `funcionario_coactiva` | Providencias (firma) | Sí |
| G SAE | a, b | `coactiva_expediente.sae_user_id` → `app_user.display_name`; si es null, el nombre del tenant · `abogado_secretario` | Providencias | Sí (SAE o tenant) |
| H Declaratoria plazo vencido | c, d | No existe | Liquidación previa / orden de cobro / OPI (cita la declaratoria). Si no, COVIS | Vacío |
| I Valores recuperados | e, d | Suma de `coactiva_embargo_registro.valor_transferido` + abonos; confirmación en COVIS · parcial: `monto_embargo_total`, `monto_abono` | Oficio de respuesta de transferencia, print COVIS | Vacío |
| J Nº juicio | a, b | `coactiva_expediente.nro_juicio` · `numero_juicio_coactivo` | OPI y todas las providencias | Sí |
| K Etapa procesal | a | Solo `etapa_verificada` (la que confirmó la abogada), con el nombre del banco (`CoactivaMatrizEtapas`). Ni la reportada por el banco ni la sugerida por la IA: el informe lo entrega el estudio | Todo el expediente | Sí (solo confirmada; sin confirmar = NO) |
| L Última actuación | c, a | `coactiva_expediente.fecha_ultima_actuacion` = fecha de generación en Lexia o PATCH manual. La IA tiene `fecha_actuacion`/`fecha_providencia`, pero sin decir de qué acto | Última providencia del PDF | Sí (fecha Lexia) |
| M Auto de pago / OPI | b | `datos_extraidos.fecha_orden_pago_inmediato`, normalizada con `CoactivaFechaTexto` (si no se interpreta, texto literal). No hay columna en BD | OPI / auto de pago | IA (fecha dd/mm/aaaa) |
| N Citación / notificación | a, c | `coactiva_expediente.fecha_citacion_opi` y `coactiva_notificacion` (hoy solo MANUAL). La IA no lista las razones por persona | Razón de notificación, boletas | Sí (una fecha) |
| O Providencia de medidas | a, b | `coactiva_medida.fecha` (la mínima; solo se crea en etapa EMBARGO) · `fecha_providencia` (cualquier providencia) | Providencia de medidas / ratificación | Sí (casi vacía) |
| P Oficio SB | b, c | Parcial: `numero_oficio`, `numero_oficio_retencion_1` (solo número) | Oficio a la SB | NO |
| Q Envío oficio SB | d, c | No existe | Comprobante de carga del portal SB (si se sube) | NO |
| R Trámite SB | d, c | No existe | Comprobante del portal SB | NO |
| S Oficio SEPS | b, c | Igual que P | Oficio a la SEPS | NO |
| T Envío oficio SEPS | d, c | No existe | Comprobante del portal SEPS | NO |
| U Trámite SEPS | d, c | No existe | Comprobante del portal SEPS | NO |
| V Oficio ANT/EMOV/ATM/CTE | c | No existe | Oficio a tránsito | NO |
| W Envío oficio tránsito | d, c | No existe | Fe de recepción / Quipux | NO |
| X Respuesta tránsito nº | c | No existe. Hay tipo de archivo `RESPUESTA_ENTIDAD` | Oficio de respuesta | NO |
| Y Respuesta tránsito fecha | c | No existe | Oficio de respuesta | NO |
| Z Oficio gravamen RP | c | No existe | Oficio al Registro de la Propiedad | NO |
| AA Envío oficio RP | d, c | No existe | Fe de recepción | NO |
| AB Respuesta RP nº | c | No existe | Certificado / oficio del RP | NO |
| AC Respuesta RP fecha | c | No existe | Certificado / oficio del RP | NO |
| AD Acta de embargo de bien | c | No existe. `fecha_embargo` es ambiguo (valores o bienes). `coactiva_embargo_*` es embargo de **valores** (DATA 2), no de bienes | Acta de embargo | NO |
| AE Inscripción del embargo | c | No existe | Razón de inscripción del RP | NO |
| AF Fecha avalúo | c | No existe (el prompt AVALUO lo busca, pero no hay clave) | Informe pericial | NO |
| AG Valor avalúo | c | No existe | Informe pericial | NO |
| AH Descripción del bien | c | No existe | Informe pericial / acta de embargo | NO |
| AI Señalamiento de remate | c | No existe | Providencia de señalamiento | NO |
| AJ Aviso de remate | c | No existe | Aviso / publicación | NO |
| AK Postores | c | No existe | Acta de remate / calificación de posturas | NO |
| AL Convenio SI/NO | a, e | `coactiva_expediente.convenio_usado` | Convenio / resolución | Sí |
| AM Fecha convenio | b | `datos_extraidos.fecha_convenio`, normalizada | Convenio | IA (fecha dd/mm/aaaa) |
| AN Resolución convenio | b | `datos_extraidos.numero_resolucion_facilidad` | Resolución de aprobación | IA |
| AO Cuotas | b | `datos_extraidos.numero_cuotas` (entero si es número) | Resolución / tabla de amortización | IA |
| AP Providencia de suspensión | c, a | `coactiva_expediente.suspendido` + `suspension_motivo`, sin fecha | Providencia de suspensión | NO |
| AQ Observaciones | a, e | `coactiva_expediente.observaciones` (manual); se podría sugerir desde `alertas_inconsistencias` | — | Sí |

Resumen: de 43 columnas, 13 se llenan desde la BD (con observaciones; G ahora con el SAE del expediente) y,
tras el Paso 1, 5 más desde la IA sin confirmar (B, M, AM, AN, AO). P/S siguen sin usarse (la IA solo da
el número, sin siglas), unas 20 exigen extraer algo nuevo del PDF y 6–8 dependen de
fuera de los PDF (H, I, Q, R, T, U, W, AA si no se sube el acuse).

---

## 3. Oficios SB / SEPS / ANT / ATM / Registro de la Propiedad

**Qué existe hoy:**

| Pieza | Sirve para oficios N:M | Por qué |
|---|---|---|
| `coactiva_archivo` tipo `OFICIO` / `RESPUESTA_ENTIDAD` | No | Un archivo pertenece a un expediente (`expediente_id`) |
| `coactiva_actuacion` (oficios generados con plantilla) | No | Una actuación = un expediente |
| `coactiva_medida` | No | `tipo` libre, `descripcion`, `fecha`, `estado`. Sin entidad, oficio, trámite ni respuesta |
| `coactiva_embargo_lote` / `_registro` | No aplica | Es DATA 2 (embargo de valores). Tiene `numero_oficio_respuesta` por registro |

No hay entidad de oficio ni relación oficio ↔ expedientes. El PLAN ya la diseñó y la propuesta
la sigue, ajustada a lo que muestran los datos.

**Propuesta de modelo** (las dos tablas con `tenant_id NOT NULL` y RLS `tenant_isolation`, regla 1.1
de `REGLAS-DESARROLLO.md`):

```
app.coactiva_oficio
  id, tenant_id,
  entidad            SB | SEPS | ANT | EMOV | ATM | CTE | PORTOVIAL | REGISTRO_PROPIEDAD | MINTRAB | OTRA
  entidad_detalle    cantón o nombre del registro (ej. "RP Portoviejo")
  tipo_solicitud     RETENCION | GRAVAMEN | PROHIBICION_ENAJENAR | LEVANTAMIENTO | EMBARGO | IMPEDIMENTO_CARGO
  numero             literal tal como consta
  numero_normalizado mayúsculas, sin espacios, cirílicos→latinos, sin punto final
  fecha_oficio, fecha_envio
  archivo_id         PDF del oficio (si está en Lexia)
  origen             IA | MANUAL | GENERADO
  estado_revision    (ver §4.4)
  created_at, created_by, updated_at, updated_by, deleted_at, row_version
  UNIQUE (tenant_id, entidad, numero_normalizado)

app.coactiva_oficio_expediente
  oficio_id, expediente_id, tenant_id
  participante_id    NULL; a quién se le pidió la retención si el oficio lo dice
  nro_tramite        por juicio: hay oficios SB/SEPS con trámites distintos según el juicio
  respuesta_numero, respuesta_fecha, respuesta_archivo_id
  resultado          SIN_RESPUESTA | CON_BIENES | SIN_BIENES | RETENIDO | OTRO
  estado_revision, analisis_id, foja, extracto
  PK (oficio_id, expediente_id)
```

Notas:
- El trámite va en la relación porque en los datos un mismo oficio tiene trámites distintos.
  La pantalla puede escribirlo una vez para todos los juicios del oficio.
- Las respuestas de ANT y RP son por juicio (X, Y, AB, AC): también van en la relación.
- `coactiva_secuencia_oficio` (numeración `0001-2026-MXBM-SB-BANECUADOR`) hace falta cuando Lexia
  emita los oficios. Para el informe no.
- Más adelante, `coactiva_medida.oficio_id` liga la medida con su oficio.
- Las pestañas `BUSCAR X MANTA` y `PORTOVIEJO` salen de un join de estas dos tablas filtrado por
  oficina y entidad SB/SEPS.

---

## 4. Propuesta

### 4.1 Salida de la IA: lista de actuaciones con fecha y evidencia

No cambiar `datos_extraidos`: lo usan `CoactivaPlantillaDataMapper` y las plantillas. Agregar al
JSON del diagnóstico un bloque nuevo, una lista, porque un expediente tiene varios oficios,
boletas y providencias:

```json
"actuaciones_detectadas": [
  {
    "tipo": "OFICIO_RETENCION",
    "entidad": "SB",
    "entidad_detalle": null,
    "numero": "0003-2026-MXBM-SB-BANECUADOR B.P.",
    "fecha": "2026-01-30",
    "fecha_literal": "30 de enero de 2026",
    "participante_cedula": null,
    "medio": null,
    "valor": null,
    "descripcion": null,
    "foja": 41,
    "extracto": "cita literal de hasta 180 caracteres"
  }
]
```

Tipos (cubren las columnas M–AP y H): `DECLARATORIA_PLAZO_VENCIDO`, `OPI`, `RAZON_NOTIFICACION`
(con `participante_cedula`, `medio` BOLETA/PERSONAL/CORREO y número de boleta en `descripcion`),
`PROVIDENCIA_MEDIDAS`, `OFICIO_RETENCION` (SB/SEPS), `OFICIO_TRANSITO`, `RESPUESTA_TRANSITO`,
`OFICIO_GRAVAMEN_RP`, `RESPUESTA_RP`, `ACTA_EMBARGO_BIEN`, `INSCRIPCION_EMBARGO`, `AVALUO`
(`valor`, `descripcion`), `SENALAMIENTO_REMATE` (`descripcion`: PRIMERO/SEGUNDO/TERCERO),
`AVISO_REMATE`, `ACTA_REMATE` (`descripcion`: hubo postores sí/no), `CONVENIO`,
`RESOLUCION_CONVENIO` (`numero`, `valor` = cuotas), `PROVIDENCIA_SUSPENSION`, `OTRA_PROVIDENCIA`
(para la columna L).

**Cambios en el prompt.** El texto está en dos lugares: las instrucciones por etapa en
`app.coactiva_prompt_catalog` (`V62__coactiva_analisis_expediente.sql:45-150`) y las reglas comunes
y el formato en Java (`CoactivaDiagnosticoParser.java:25-160`). El cambio va en Java, en `FORMATO_JSON`:
- Agregar el bloque con su esquema y un tope (por ejemplo 40 elementos por bloque de OCR).
- Fecha en ISO `AAAA-MM-DD` **y** el literal. Si la fecha es ilegible: `fecha` null, literal sí.
- Solo actuaciones con extracto literal y foja (misma regla que ya rige para la etapa).
- Reusar la distinción que ya existe: solicitada / ordenada / notificada / ejecutada / levantada.
  Un borrador o una solicitud no cuentan como `PROVIDENCIA_MEDIDAS`.
- Para `numero` de oficios: el código completo tal como consta. Hoy la regla pide "solo el número";
  dejarla para `datos_extraidos` y no para este bloque.
- Una razón de notificación por persona y por boleta.

**Unión de resultados.** Juntar las listas de todos los bloques y todos los archivos sin pisar
(clave: `tipo` + `numero` o `fecha` + `participante_cedula`), con el `archivo_id` de origen, igual
que hoy `hitos_acumulados` (`CoactivaDiagnosticoMerge.java:155-166`). Reanalizar un archivo reemplaza
solo lo que aportó ese archivo. De paso, llenar `hitos_acumulados[].fecha_hito`.

**Piezas sueltas.** Las respuestas del RP y de tránsito y los acuses del portal SB/SEPS suelen llegar
como archivos aparte (`OFICIO`, `RESPUESTA_ENTIDAD`, `PROVIDENCIA`). Hoy esa validación solo da
aprobado/rechazado. Propuesta: para esos tipos, que `CoactivaValidacionIaWorker` pida también
`actuaciones_detectadas` con el mismo esquema.

Costo: más salida por bloque de 80.000 caracteres. Medirlo con `ia_log_consumo` (V127) antes de
activarlo para todos.

### 4.2 Tablas y campos nuevos

| Qué | Para qué |
|---|---|
| `coactiva_hito` (nueva) | Una fila por actuación del expediente que no es oficio ni notificación: id, tenant_id, expediente_id, tipo, fecha, numero, valor, descripcion, participante_id, archivo_id, foja, extracto, analisis_id, origen (IA/MANUAL/SISTEMA), columnas de revisión (§4.4), deleted_at. Columnas H, L, M, O, AD–AK, AM–AP |
| `coactiva_oficio` + `coactiva_oficio_expediente` (nuevas) | §3. Columnas P–AC. **Hecho en V134** (07/12), con `coactiva_oficio_embargo` (líneas de EMB) y `coactiva_oficio_secuencia`; el trámite quedó por oficio, no por juicio |
| `coactiva_notificacion` (cambio) | Agregar `analisis_id`, `foja`, `extracto` y las columnas de revisión. La IA inserta con `fuente = 'IA'`. Columna N |
| `coactiva_oficina.zonal` (cambio) | La zonal es fija por oficina. Columna B. Llenarla desde el acta |
| `coactiva_informe_mensual` (nueva, como en el PLAN V56) | Foto del informe: periodo `AAAA-MM`, oficinas, generado_por/at, filas en jsonb, archivo, estado BORRADOR/ENVIADO. Sin esto no se puede volver a sacar el informe de un mes pasado tal como se entregó |
| Columna I | Sin tabla nueva en esta fase: suma de `coactiva_embargo_registro.valor_transferido`. Los abonos y pagos de convenio dependen de COVIS (§5) |

Todo en **una migración V131**. La rama actual llega a V129, `origin/feat/escrituracion-frontend`
tiene V130 y `origin/develop` está en V126. Ojo: `feat/escrituracion-frontend` no tiene V129,
así que el orden al juntar ramas en develop hay que revisarlo. No la creé.

Aparte de la migración (decisión de negocio): revisar la regla que solo permite registrar
medidas en etapa `EMBARGO` (§0.6).

### 4.3 Endpoint

Extender `CoactivaMatrizController`, sin crear otro:

```
GET /api/v1/coactivas/reportes/informe-mensual?periodo=2026-11&oficina=CHONE&oficina=MANTA
    &incluir=confirmados|todos   (por defecto: todos, con marca)
    → xlsx
GET /api/v1/coactivas/reportes/informe-mensual/vista?periodo=…&oficina=…
    → JSON: filas + estado de cada celda (IA sugerido / confirmado / manual / falta)
POST /api/v1/coactivas/reportes/informe-mensual/{periodo}/cerrar
    → guarda la foto en coactiva_informe_mensual
GET /api/v1/coactivas/reportes/oficios?entidad=SB&oficina=…&periodo=…
    → xlsx como las pestañas BUSCAR X MANTA / PORTOVIEJO
```

- **Permiso** `coactivas:reportes:leer`. La matriz actual pide `coactivas:expediente:leer`
  (`CoactivaMatrizService.java:128`).
- **Tenant** desde `AuthContext` y filtro explícito por `tenant_id` (reglas 1.2 y 1.3).
- **Formato:** la misma plantilla. Cabecera en las filas 1-3, datos desde la fila 4. Regla del banco
  que ya está en código: A–I vacío si no se sabe; K–AP `NO`. Fechas como fecha `dd/mm/aaaa`. Varias
  boletas en N como texto `dd/mm/aaaa - dd/mm/aaaa`, como lo escriben hoy.
- **Mes:** cada columna toma la actuación más reciente con fecha **≤ último día del periodo**. La
  etapa sale de `coactiva_etapa_historial` a esa fecha. Esto da la foto al cierre del mes; hay que
  confirmarlo (§5).
- **Celdas con sugerencia sin confirmar:** relleno amarillo y un comentario de celda con archivo y
  foja. Así el Excel sirve de hoja de revisión. El que se entrega al banco se descarga con
  `incluir=confirmados`.
- **Columna G:** usar `sae_user_id` y, si falta, el nombre del tenant.
- **AR y AS** (etapa anterior y fecha de cambio): moverlas a otra hoja o quitarlas si el banco no
  acepta columnas extra.
- Generación síncrona: 843 filas con 6–7 consultas por lote, como hoy.

### 4.4 Cómo se distingue lo de la IA de lo que confirmó la abogada

Mismo patrón que ya usa la etapa (`etapa_sugerida_ia` → `etapa_verificada`, `etapa_confirmada_por`,
`etapa_confirmada_at` en `coactiva_expediente`), llevado a cada dato:

```
estado_revision  SUGERIDO | CONFIRMADO | CORREGIDO | MANUAL | DESCARTADO
valor_ia         jsonb: lo que propuso la IA (se guarda aunque la abogada lo corrija)
revisado_por, revisado_at
analisis_id, archivo_id, foja, extracto   (de dónde salió)
```

Va en `coactiva_hito`, `coactiva_oficio`, `coactiva_oficio_expediente` y `coactiva_notificacion`.

Reglas:
- La IA solo crea o actualiza filas `SUGERIDO`. Nunca toca `CONFIRMADO`, `CORREGIDO` ni `MANUAL`.
- Si un análisis nuevo encuentra un valor distinto de uno confirmado, no lo pisa: crea una
  `coactiva_tarea_sugerida` "Revisar discrepancia" con los dos valores.
- Confirmar y corregir deben poder hacerse en lote (principio 7 del PLAN: "Masivo primero"), por
  ejemplo todas las fechas de OPI sugeridas de una oficina.
- Cada confirmación o corrección escribe un `coactiva_evento` (como pide `coactivas-actuaciones.md`).
- Permiso para confirmar: `coactivas:diagnostico:confirmar`, el mismo que confirma la etapa
  (pendiente de confirmar, §5).
- El semáforo (`CoactivaSemaforoService`) debe contar solo notificaciones `CONFIRMADO` o `MANUAL`,
  para que una sugerencia de la IA no saque un juicio del rojo sin revisión.

---

## 5. Dudas para confirmar con las abogadas

> Actualizado el 2026-12-07 con las reuniones del 2 y 4 de diciembre. Detalle y plan en
> `docs/PLAN_COACTIVAS_NUEVA_IDEA.md`. **[RESUELTA]** = cerrada; **[EN PARTE]** = queda una parte abierta.

1. **[EN PARTE] 15 campos o 43 columnas.** Resuelto: la base es el informe largo de 43 columnas
   (BASE GENERAL). Sigue abierto: El PLAN y `flujo_coactivas.md` hablan de 15 campos obligatorios;
   el Excel tiene 43 columnas. Los 15 parecen grupos (por ejemplo, "medidas por entidad" = P–AC,
   14 columnas). ¿Cuáles son obligatorias y cuáles pueden ir en `NO`?
2. **Alcance.** ¿El informe lleva solo los juicios del SAE (281) o toda la cartera de la UEC (843,
   incluidos los de otros 2 SAE, que solo traen A–J)?
3. **[EN PARTE] Periodo.** Resuelto: es la foto del mes (al cierre), separada por delegado; lo que más
   cambia es la etapa y la última actuación. Sigue abierto el día de corte y el plazo. Original: ¿Es la foto al cierre del mes o solo lo que se movió en el mes? ¿Cuál es el día de
   corte y el plazo de entrega (¿primeros 5 días?)?
4. **Valores de relleno.** ¿Qué significan y cuándo se usan `NO`, vacío, `NO ASIGNADOS`,
   `NO NOTIFICADO`, `N/E`? ¿El banco exige `NO` o acepta celda vacía?
5. **Columna H.** Está llena en los 281 juicios. ¿De dónde sale: OPI, liquidación, orden de cobro,
   COVIS o el acta de entrega?
6. **Columna I.** ¿Qué entra en "valores recuperados": embargos, abonos, pagos de convenio? ¿Es el
   acumulado o lo del mes? ¿Se toma de COVIS?
7. **Columna L.** ¿Fecha del último documento del expediente físico o de lo último hecho en Lexia?
8. **[EN PARTE] Columna N.** Resuelto: el informe lleva solo al deudor principal. Sigue abierto qué
   poner con 2 boletas y con boletas sin firma/fecha. Original: ¿Fecha de notificación al deudor principal o a todos (codeudores y garantes)?
   Con 2 boletas, ¿las dos fechas o la última?
9. **Columna O.** ¿Primera providencia de medidas o la última ratificación?
10. **[EN PARTE] Oficios repetidos.** Resuelto: el nº de trámite es por oficio (la SB/SEPS envía un
    correo con el trámite al subir cada oficio); el número de oficio nunca se repite y un oficio cubre
    varios juicios agrupados por fecha de providencia. Sigue abierto qué oficio va si hay reenvíos y
    por qué 3 oficios tienen trámites distintos por juicio. Original: Si un juicio tiene varios oficios a la SB (reenvío o ratificación), ¿cuál
    va? ¿El nº de trámite es por juicio o por oficio? (Hay oficios con trámites distintos.)
11. **[RESUELTA] Q, R, T, U.** No están en los PDF del juicio: llegan por correo de la SB/SEPS. Captura
    manual por oficio (nº de trámite + fecha de envío); a futuro, subir el PDF del correo y extraerlo
    con IA. Original: ¿Existe un comprobante del portal SB/SEPS que se pueda subir como PDF? Si no,
    esas columnas son captura manual.
12. **V–Y.** Es una sola columna para ANT, EMOV, ATM, CTE. Si hay oficios a varias, ¿cuál va o se
    juntan?
13. **Etapas (K).** ¿Cuál es la lista oficial del banco? En el Excel solo aparecen 4 valores.
    Lexia escribe `PRIMER SEÑALAMIENTO` para remate y `CONVENIO DE PAGO` para convenio
    (`CoactivaMatrizEtapas.java:17-28`). `NO ASIGNADOS` ¿es una etapa?
14. **[EN PARTE] Columnas extra.** Resuelto: la hoja INTERVINIENTES sale del informe (solo deudor
    principal) y pasa a la "data" por agencia. AR/AS: se propone quitarlas porque la comparación de
    etapas la cubre el informe corto; falta el visto bueno. Original: ¿El banco acepta que el archivo traiga AR, AS y la hoja INTERVINIENTES?
15. **[RESUELTA] Pestañas de oficios.** Eran de trabajo (se llenaban con BUSCARX); no se entregan ni
    se modelan. Original: ¿`BUSCAR X MANTA` y `PORTOVIEJO` se entregan al banco o son de trabajo?
16. **Medidas solo en embargo.** Hoy Lexia no deja registrar una medida cautelar si la etapa
    verificada no es `EMBARGO`. ¿Es correcto?
17. **Quién confirma.** ¿Cualquier abogada o solo la senior?
18. **Suspensión (AP).** ¿En qué casos se suspende: convenio, pago, orden del banco?
19. **Zonal (B).** ¿Es fija por oficina?
20. **Formato de fechas.** ¿El banco acepta fechas escritas en texto (`4 DE ENERO DE 2023`) o
    exige formato de fecha?

### Dudas de la matriz de oficios (fase 2, 07/12)

Salen al importar `NUMERO DE OFICIOS.xlsx` (378 oficios en 7 pestañas). Entre corchetes, lo que hace
Lexia mientras no haya respuesta.

21. **Números repetidos.** Dijeron que el número no se repite, pero la matriz trae SB 0001 en
    Portoviejo y en Manta (trámites distintos), SEPS 0012, LEV 0017, EMB 0086 (dos juicios y dos
    trámites) y SB 0006/0014/0015/0016 que están en la pestaña SB y también en la de levantamientos
    con código `-SB-`. ¿Cuál es el bueno, o son oficios distintos que se numeraron mal? *[Se importan
    todos y quedan «por revisar»; lo que emita Lexia sí es único.]* Aparte: en EMBARGOS, 18 números
    aparecen en dos filas del mismo juicio; se tomaron como un oficio con dos líneas (otra cuenta u
    otro banco).
22. **Sucursales fuera del catálogo.** El Carmen, Jipijapa y Flavio Alfaro no estaban como agencia.
    *[V134 las agrega: El Carmen → unidad Chone, Jipijapa → Manta, Flavio Alfaro → Pedernales;
    «CHONE-EL CARMEN» → Chone; «GUAYAQUIL 1/2» → Guayaquil.]* ¿Es correcto?
23. **Z–AC (Registro de la Propiedad).** No hay pestaña de gravamen al RP. ¿Z–AC salen de los
    oficios de embargo de inmueble (EBI) dirigidos al registrador, o hay otro control? La pestaña EBI
    solo trae «FECHA DE RECIBIDO». *[Z = número del EBI al registrador, AA = esa fecha; AB/AC
    (respuesta) se llenan a mano en la pantalla de oficios.]*
24. **«PARTE 1 / 2 / 3».** Una misma fecha de providencia repartida en varios oficios SB/SEPS.
    ¿Cómo se sabe qué juicios van en cada parte? *[Lexia sugiere los mismos juicios a todas las partes
    y la abogada confirma o descarta.]*
25. **MDT (Ministerio del Trabajo).** No tiene columna en BASE GENERAL. ¿Va en algún informe?
    *[Solo se registra.]*

---

## 6. Avisos sobre el estado del repo

- LexiaBack y LexiaFrom están en `feat/coactivas-ajustes-reunion`, no en `develop`, y tienen
  cambios sin commitear que incluyen todo el paquete `reportes/` y la pantalla de la matriz.
  Cualquier implementación del informe debe partir de ese trabajo.
- Este archivo es el único cambio de este análisis y no está commiteado.
