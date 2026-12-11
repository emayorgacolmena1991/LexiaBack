# Coactivas: plan de la "nueva idea" (reuniones del 2 y 4 de diciembre)

Estado: análisis y plan. Sin cambios de código ni migraciones. Fecha: 2026-12-07.
Rama: `feat/coactivas-ajustes-reunion` en LexiaBack y LexiaFrom.
Base: `docs/ANALISIS_INFORME_DER.md` (03/12), `docs/REGLAS-DESARROLLO.md`,
`informacion/PLAN_MODULO_COACTIVAS.md` y el código del paquete `coactivas/`.

**Cambio de estado respecto al análisis del 03/12:** el paquete `coactivas/reportes/` **ya está
commiteado** (`25221ac` informe mensual y de etapas; `6ee065e` control de juicios, vista previa
y columnas de IA). Hoy hay tres informes en `CoactivaMatrizController`: `/matriz` (BASE GENERAL),
`/etapas` (dos cortes de etapa) y `/control` (formato de trabajo Daule). La última migración de la
rama es **V130** (`V130__ingesta_lote_borrado_logico.sql`, traída de `feat/escrituracion-frontend`);
`origin/develop` está en V126. La próxima es **V131**.

Rutas abreviadas: `coactivas/` = `LexiaBack/src/main/java/com/lexia/api/modules/expedientes/coactivas/`;
`migration/` = `LexiaBack/src/main/resources/db/migration/`; `front/` = `LexiaFrom/src/app/features/coactivas/`.

---

## a) Punto por punto: qué hay, qué falta, qué cambia

### 1. Lexia reemplaza la base interna (formato Daule)

**Ya existe**
- Búsqueda por cualquier interviniente, por nombre o cédula, en la bandeja: el filtro `q` busca en
  juicio, operación y en `coactiva_participante.nombre_completo` / `identificacion` con una
  subconsulta (`coactivas/expediente/CoactivaBandejaService.java:184-199`). El front ya lo ofrece
  ("Buscar juicio, deudor o cédula", `front/coactivas-bandeja.page.html:71`).
- Índice por cédula: `ix_coactiva_participante_identificacion` (`migration/V50__coactivas_nucleo.sql:251`).
- Ficha de participantes con cédula y rol en el expediente (`front/coactivas-expediente.page.html:410-480`),
  escondida detrás de un botón.
- Export con el formato Daule: `GET /reportes/control` (`coactivas/reportes/CoactivaControlService.java:108-122`,
  plantilla `CONTROL_JUICIOS.xlsx`, 42 columnas, `CoactivaControlExcel.java:20-25`). Trae deudor,
  codeudor, 2 garantes con cédula, notificaciones RPV/OPI por persona, medidas, correos, acción y
  última actuación.

**Falta**
- La bandeja solo muestra al deudor (`ExpedienteResumen.deudorNombre/deudorIdentificacion`,
  `CoactivaExpedienteDtos.java:27-38`). Si la coincidencia es un garante, la abogada no ve por qué
  salió el juicio. Hay que devolver **quién coincidió** (rol, nombre, cédula).
- La búsqueda no ignora tildes (`lower(...) like`, sin `unaccent`) y no hay índice para `%texto%`
  (no existe `pg_trgm` en las migraciones). Con unos miles de expedientes basta; con más, índice
  trigram en V131.
- El resumen del expediente (cabecera) no lista a todos los intervinientes: hay que abrir la ficha.
- `/control` agrupa por UEC **tomada del acta** (`coactiva_acta.uec_nombre`, texto libre;
  `CoactivaControlService.java:180-186`); un expediente sin acta cae en "SIN UEC". No agrupa por
  agencia ni por delegado.
- `/control` corta en 1 codeudor y 2 garantes (`CoactivaControlService.java:194-197`). Si hay más,
  se pierden en la "data".

**Cambia respecto a ANALISIS_INFORME_DER.md**
- El análisis no cubría este uso (atención de llamadas y providencias). La hoja `INTERVINIENTES` que
  hoy sale en el informe mensual (`CoactivaMatrizService.java:545-564`) **se muda a la data**: el
  informe lleva solo al deudor principal (punto 2).

### 2. Informe mensual: solo el largo, separado por delegado

**Ya existe**
- `GET /reportes/matriz` y `/matriz/vista` / `/matriz/excel-vista` (`CoactivaMatrizController.java:42-117`)
  con la plantilla de 43 columnas. Llena 13 desde la BD y 5 desde la IA marcadas en amarillo.
- Columna E ya es solo el deudor (`CoactivaMatrizService.java:507-508,527`).
- Etapa a una fecha de corte: `etapaAl(...)` sobre `coactiva_etapa_historial`
  (`CoactivaMatrizService.java:371-395`). La usa `/etapas`.
- `/etapas` **ya es casi el informe corto**: compara dos meses (`registrada`, `actualizada`), con
  títulos de mes dinámicos (`CoactivaEtapasExcel.java:62-66`) y `soloCambios`.

**Falta**
- **Separar por delegado.** Hoy se eligen oficinas y todo sale en una hoja
  (`CoactivaMatrizService.java:157-171`). Hace falta un archivo por delegado (o un ZIP con uno por
  delegado) y que el delegado se resuelva **al cierre del periodo** (punto 3).
- **Periodo.** `/matriz` no recibe mes: toma la etapa actual (`:531`) y nombra el archivo con
  `YearMonth.now()` (`:167`). Para la "foto del mes" debe recibir `periodo` y usar `etapaAl(fin de mes)`,
  igual que `/etapas`.
- Quitar del informe largo la hoja `INTERVINIENTES` y las columnas extra AR/AS
  (`CoactivaMatrizExcel.java:36,63`): la comparación de etapas la cubre el corto.
- Permiso: la matriz pide `coactivas:expediente:leer` (`CoactivaMatrizService.java:159`); existe
  `coactivas:reportes:leer` (`CoactivaPermisos.java:11`) sin usar aquí.
- Opción `tipo=LARGO|CORTO` en el mismo endpoint (hoy son dos rutas).

**Cambia respecto a ANALISIS_INFORME_DER.md**
- §1: las pestañas `BUSCAR X MANTA` / `PORTOVIEJO` **no se modelan** (eran de trabajo). Se elimina el
  endpoint `/reportes/oficios` propuesto en §4.3.
- §4.3: el endpoint pasa a ser por **delegado y periodo**, no por lista de oficinas.
- §5 duda 3 resuelta: es la foto al cierre del mes.
- Corto = `/etapas` reconvertido; no hace falta otro Excel.
- Ojo con el corto: `coactiva_etapa_historial.created_at` es **cuando la abogada confirmó la etapa en
  Lexia**, no la fecha de la providencia. Un juicio que llegó en febrero ya en medidas y se confirmó en
  marzo saldrá "sin etapa" en el corte de febrero. Para los 400 procesos de enero conviene confirmar
  la etapa al recibirlos.

### 3. Delegados ↔ agencias con vigencia

**Ya existe**
- `coactiva_oficina` (`migration/V50__coactivas_nucleo.sql:14-25`): catálogo plano. Mezcla unidades
  (Portoviejo, Manta, Chone, Pedernales, Daule, Guayaquil) y agencias (Bahía, Calceta, Rocafuerte;
  `V57__coactivas_oficinas_agencia.sql:1-2` dice que son agencias, no UEC). No distingue una de otra.
- `coactiva_delegado` con `vigente_desde/hasta` **del delegado** (V50:45-63; `CoactivaDelegado.vigenteEn`,
  `CoactivaDelegado.java:103`).
- `coactiva_delegado_oficina` (V50:66-74): delegado ↔ oficina **sin fechas**. Se edita desde admin
  (`CoactivaAdminController`, `PUT /api/v1/admin/coactivas/delegados/{id}` reemplaza todas las
  oficinas del delegado, `CoactivaDelegadoService.java:89-96`).
- `resolverUnico(oficina, fecha)` (`CoactivaDelegadoService.java:157-173`) elige el delegado al crear
  el expediente (`CoactivaExpedienteService.java:215`) y lo guarda en `coactiva_expediente.delegado_id`.
  Si la oficina tiene más de uno (Guayaquil), queda sin asignar.
- `coactiva_acta.uec_nombre` (V55): la UEC como texto libre del acta.

**Falta**
- Historia de la asignación: si mañana se cambia la oficina de un delegado, se pierde a quién
  correspondía en meses pasados. El informe de noviembre saldría con el delegado de diciembre.
- Distinguir agencia de unidad, y que la unidad (columna D) no dependa del acta.
- Reasignar en lote `coactiva_expediente.delegado_id` cuando cambia la asignación (hoy queda el de la
  creación).

**Propuesta: agencia → unidad → delegado, con vigencia**

```
coactiva_oficina            = AGENCIA (lo que hay; Daule, Pedro Carbo, Balzar, Empalme, Santa Lucía, Colimes...)
coactiva_unidad             = UEC (Manta, Chone, Pedernales, Portoviejo, Daule, Daule-Balzar?...) + zonal
coactiva_unidad_oficina     = agencia ∈ unidad, con vigente_desde / vigente_hasta
coactiva_delegado_oficina   = delegado ← agencia, se le agregan id, vigente_desde / vigente_hasta
```

Reglas:
- **Delegado de un expediente en el periodo P** = el delegado con asignación vigente para su agencia el
  último día de P. Si hay más de uno (Guayaquil), el `delegado_id` del expediente. Si no hay ninguno,
  el `delegado_id` del expediente.
- **Unidad** (columna D) = la unidad vigente de la agencia ese día; si no hay, `acta.uec_nombre`.
- **Zonal** (columna B) = `coactiva_unidad.zonal` (resuelve la columna B que hoy sale de la IA).
- Cambiar una asignación nunca edita la fila vigente: se cierra (`vigente_hasta = día anterior`) y se
  crea otra. Así los informes pasados no cambian.
- La división de Daule de esta semana queda como: cerrar `DAULE → delegado X` en todas las agencias
  y abrir `Daule, Pedro Carbo → delegado X` y `Balzar, Empalme, Santa Lucía, Colimes → delegado Y`
  desde la fecha de la resolución.
- Al guardar una asignación nueva, la pantalla ofrece "Actualizar el delegado de N expedientes de esas
  agencias" (un `UPDATE` + `coactiva_evento` por expediente). El delegado firmante de las providencias
  sigue saliendo de `coactiva_expediente.delegado_id`.
- Admin: pantalla "Unidades y agencias" con línea de tiempo por agencia. Permiso
  `admin:coactivas:configurar` (`CoactivaPermisos.java:12`).

Si las abogadas confirman que no existe "unidad" aparte del delegado (cada informe = un delegado y la
UEC es solo un nombre), se omite `coactiva_unidad*` y la columna D sale de un campo `uec_nombre` en
la asignación. Ver dudas.

### 4. Oficios

**Ya existe**
- Nada del modelo de oficios. El PLAN lo diseñó (`coactiva_secuencia_oficio`, `coactiva_oficio`,
  `coactiva_oficio_expediente`, `informacion/PLAN_MODULO_COACTIVAS.md:196-202`) y no hay migración.
- `numero_oficio` está en la lista de variables que no se piden a la IA y quedan para llenar a mano
  (`coactivas/actuacion/CoactivaPlantillaDataMapper.java:716-721`): hoy la abogada escribe el número.
- La IA extrae `numero_oficio` / `numero_oficio_retencion_N` "solo el número"
  (`coactivas/ia/CoactivaDiagnosticoParser.java:127`).
- Archivos tipo `OFICIO` y `RESPUESTA_ENTIDAD` ligados a un solo expediente (V50, `coactiva_archivo`).
- `coactiva_embargo_registro.numero_oficio_respuesta` (DATA 2, por registro).

**Falta**
- Secuencia por entidad que no repita números, con bloqueo (`SELECT … FOR UPDATE`).
- Oficio ↔ muchos expedientes, agrupados por fecha de providencia.
- Nº de trámite y fecha de envío SB/SEPS, capturados a mano por oficio.
- Carga de la matriz de oficios 2025 (cuando la suban al Drive).

**Cambia respecto a ANALISIS_INFORME_DER.md §3**
- El **nº de trámite va en el oficio**, no en la relación: la SB/SEPS manda un correo por oficio subido.
  Se deja un campo opcional en la relación para las excepciones que mostró el Excel (2 oficios SB y
  1 SEPS con trámites distintos por juicio).
- Se suma `coactiva_secuencia_oficio` ya en esta fase (antes "no hace falta para el informe"): las
  abogadas piden que el número nunca se repita.
- Entidades/tipos de secuencia: `SB`, `SEPS`, `LEV` (levantamientos), `EMB` (embargos de valores),
  `MT` (Ministerio de Trabajo), `ANT`, `EMB_BIEN` (embargo de bienes). `RP` queda como entidad de
  oficio; si tiene secuencia propia, ver dudas.
- Se agrega `fecha_providencia` y `objetivo_medida` al oficio (columnas de la matriz 2025).
- Captura futura: subir el PDF del correo de la SB/SEPS y extraer nº de trámite y fecha con IA; queda
  `SUGERIDO` hasta confirmar (punto 5).

### 5. IA y notificaciones por persona

**Ya existe**
- `coactiva_notificacion` por participante, con `acto`, `medio`, `numero_boleta`, `fecha`, `archivo_id`,
  páginas, `valida` y `fuente IA|MANUAL` (V50:256-278).
- Solo se crean a mano (`CoactivaExpedienteService.java:534-563`, fuente `MANUAL`).
- El semáforo da por notificado con 1 personal/correo o 2 boletas válidas
  (`CoactivaSemaforoService.java:94-106`).
- Patrón sugerido → verificado para la etapa (`etapa_sugerida_ia`, `etapa_verificada`,
  `etapa_confirmada_por/at` en `coactiva_expediente`; `confirmarEtapa` y `batchConfirmar`,
  `CoactivaExpedienteService.java:401-434`).
- El prompt ya distingue solicitada/ordenada/notificada (`CoactivaDiagnosticoParser.java:27-36`), pero
  `datos_extraidos` es plano y no lista razones por persona (ANALISIS §0.3).

**Falta**
- Bloque `actuaciones_detectadas` en el JSON del diagnóstico (diseñado en ANALISIS §4.1), empezando
  solo por `RAZON_NOTIFICACION`: persona (cédula y nombre), acto (RPV/OPI/PROVIDENCIA), medio,
  nº de boleta, fecha ISO + literal, **firmada sí/no**, foja y extracto.
- Volcar eso a `coactiva_notificacion` con `fuente = 'IA'`, `estado_revision = 'SUGERIDO'`.
- Regla Daule: boleta adjunta **sin firma o sin fecha** → `valida = false`, nunca cuenta para el
  semáforo y crea una `coactiva_tarea_sugerida` "Boleta sin firma/fecha" (alerta).
- El semáforo solo debe contar `CONFIRMADO` y `MANUAL`.
- Pantalla de confirmación en lote ("confirmar todas las notificaciones sugeridas de este expediente /
  de esta agencia").

**Cambia respecto a ANALISIS_INFORME_DER.md §4.1/§4.4**
- Se acota la primera entrega a notificaciones (fase 3). El resto de tipos de `actuaciones_detectadas`
  y la tabla `coactiva_hito` quedan para después.
- Se agrega `firmada` y el motivo de invalidez, que no estaban.

### 6. DATA 2 = embargo de valores

**Ya está corregido en código:** `CoactivaEtapa.EMBARGO("embargo", "Embargo de valores")`
(`coactivas/CoactivaEtapa.java:15`) y `V129__coactivas_etapa_embargo_valores.sql` renombra la etapa
del proceso. En LexiaFrom no hay textos con "bienes" asociados a DATA 2.

**Falta (solo documentación):**
- `informacion/flujo_coactivas.md:720` y su copia `flujo_coactivas.md:720` (raíz): título
  "Data 2 — Embargo de bienes" → "Embargo de valores".
- `migration/V50__coactivas_nucleo.sql:365` conserva "Embargo de bienes" en la semilla: no se edita
  (regla 10.1); V129 ya lo corrige.
- Las columnas AD/AE del informe ("acta de embargo de bien mueble/inmueble") **sí** son de bienes y no
  se tocan: son otra cosa que DATA 2.

---

## b) Modelo de datos (V131) y endpoints

### V131 — `V131__coactivas_unidades_oficios_notificaciones_ia.sql`

Todas las tablas nuevas con `tenant_id NOT NULL`, FK compuesta `(x_id, tenant_id)`, RLS
`tenant_isolation` (regla 1.1) e índices para las consultas de informe (regla 8.1).

```sql
-- 3. Unidades y vigencias -------------------------------------------------
app.coactiva_unidad
  id, tenant_id, codigo, nombre, zonal VARCHAR(20), activo, sort_order, created_at
  UNIQUE (tenant_id, codigo)

app.coactiva_unidad_oficina
  id, tenant_id, unidad_id, oficina_codigo, vigente_desde DATE NOT NULL, vigente_hasta DATE NULL,
  created_at, created_by
  EXCLUDE USING gist (tenant_id WITH =, oficina_codigo WITH =,
                      daterange(vigente_desde, vigente_hasta, '[]') WITH &&)   -- requiere btree_gist (hoy
                                                                               -- no se usa en ninguna migración);
                                                                               -- si no se puede, validar en el servicio

ALTER TABLE app.coactiva_delegado_oficina
  ADD id UUID DEFAULT gen_random_uuid(), ADD vigente_desde DATE, ADD vigente_hasta DATE,
  ADD created_at, ADD created_by;
  -- backfill: vigente_desde = coalesce(delegado.vigente_desde, '2000-01-01')
  -- PK pasa de (delegado_id, oficina_codigo) a (id); índice (tenant_id, oficina_codigo, vigente_desde)
  -- ya tiene RLS tenant_isolation (V50:322-337); no hay que tocarla

-- backfill de unidades: una unidad por cada oficina existente que hoy es UEC
-- (PORTOVIEJO, MANTA, CHONE, PEDERNALES, GUAYAQUIL, DAULE); Bahía, Calceta, Rocafuerte → Portoviejo?
-- (ver dudas; si no se confirma, la migración solo crea las tablas y admin las llena)

-- 4. Oficios -------------------------------------------------------------
app.coactiva_secuencia_oficio
  tenant_id, tipo (SB|SEPS|LEV|EMB|MT|ANT|EMB_BIEN|RP|OTRO), anio, ultimo_numero, prefijo
  PK (tenant_id, tipo, anio)

app.coactiva_oficio
  id, tenant_id, tipo (mismos valores), anio, secuencia INT NULL,
  numero VARCHAR(160) NOT NULL,               -- literal: 0003-2026-MXBM-SB-BANECUADOR B.P.
  numero_normalizado VARCHAR(160) NOT NULL,   -- mayúsculas, sin espacios, cirílico→latino
  entidad, entidad_detalle, objetivo_medida (RETENCION|LEVANTAMIENTO|EMBARGO|GRAVAMEN|PROHIBICION|OTRO),
  oficina_codigo NULL, delegado_id NULL,
  fecha_providencia DATE, fecha_oficio DATE,
  nro_tramite VARCHAR(60), fecha_envio DATE, tramite_archivo_id NULL,   -- correo SB/SEPS en PDF
  archivo_id NULL, origen (GENERADO|MANUAL|IMPORTADO|IA), estado (BORRADOR|EMITIDO|ENVIADO|RESPONDIDO|ANULADO),
  estado_revision, valor_ia JSONB, revisado_por, revisado_at,
  created_at, created_by, updated_at, updated_by, deleted_at, row_version
  UNIQUE (tenant_id, numero_normalizado)
  UNIQUE (tenant_id, tipo, anio, secuencia) WHERE secuencia IS NOT NULL
  INDEX (tenant_id, fecha_providencia), (tenant_id, tipo, anio)

app.coactiva_oficio_expediente
  oficio_id, expediente_id, tenant_id,
  participante_id NULL,
  nro_tramite_propio VARCHAR(60) NULL,        -- solo si difiere del oficio
  respuesta_numero, respuesta_fecha, respuesta_archivo_id, resultado,
  estado_revision, analisis_id, foja, extracto
  PK (oficio_id, expediente_id); INDEX (tenant_id, expediente_id)

-- 5. Notificaciones sugeridas por IA -------------------------------------
ALTER TABLE app.coactiva_notificacion
  ADD estado_revision VARCHAR(16) NOT NULL DEFAULT 'MANUAL'
      CHECK (estado_revision IN ('SUGERIDO','CONFIRMADO','CORREGIDO','MANUAL','DESCARTADO')),
  ADD firmada BOOLEAN, ADD motivo_invalidez VARCHAR(120),
  ADD fecha_literal VARCHAR(120), ADD analisis_id UUID, ADD foja INTEGER, ADD extracto VARCHAR(400),
  ADD valor_ia JSONB, ADD revisado_por UUID, ADD revisado_at TIMESTAMPTZ;
  -- las existentes quedan MANUAL

-- 2. Informe del mes (V133, decidido el 07/12: uno por mes para todo el estudio) ----
app.coactiva_informe_mensual
  id, tenant_id, periodo VARCHAR(7), estado (BORRADOR|ENTREGADO),
  creado_por, creado_at, entregado_por, entregado_at
  UNIQUE (tenant_id, periodo)
app.coactiva_informe_oficina          -- se agregan una por una, con la foto de sus filas
  id, tenant_id, informe_id, oficina_codigo, filas JSONB, total, sin_etapa,
  agregado_por/at, actualizado_por/at
  UNIQUE (informe_id, oficina_codigo)

-- 1. Búsqueda ------------------------------------------------------------
CREATE EXTENSION IF NOT EXISTS pg_trgm;      -- si el rol de Flyway puede; si no, se omite
CREATE INDEX ix_coactiva_participante_nombre_trgm
  ON app.coactiva_participante USING gin (lower(nombre_completo) gin_trgm_ops) WHERE deleted_at IS NULL;
```

Notas:
- Antes de crearla: revisar ramas remotas (`origin/feat/escrituracion-frontend` también está en V130) y
  avisar el número, según la regla del equipo.
- Si fase 1 sale antes de cerrar las dudas de oficios, partir en **V131** (unidades, vigencias,
  informe, trigram) y **V132** (oficios, notificaciones). Es la opción que recomiendo: no bloquea
  diciembre por dudas de oficios.

### Endpoints

Todos con tenant de `AuthContext` y filtro explícito por `tenant_id` (reglas 1.2-1.3), permiso
concreto (2.1) y CSRF en las mutaciones (3.1).

**Fase 1 — búsqueda, resumen, data, informe largo**
```
GET  /api/v1/coactivas/expedientes?q=…            (existe) + en cada item:
       coincidencia: {rol, nombre, identificacion} | null      cuando q coincide con un no-deudor
       intervinientes: [{rol, orden, nombre, identificacion}]  (opcional, para la tabla)
GET  /api/v1/coactivas/expedientes/{id}            (existe) la cabecera muestra todos los participantes
GET  /api/v1/coactivas/reportes/data?unidad=…|oficina=…|delegadoId=…     → xlsx formato Daule
       (reemplaza a /reportes/control; una hoja por agencia; N garantes)
GET  /api/v1/coactivas/reportes/informe-mensual?periodo=2026-11&delegadoId=…&tipo=LARGO
GET  /api/v1/coactivas/reportes/informe-mensual/zip?periodo=2026-11&tipo=LARGO   → un xlsx por delegado
GET  /api/v1/coactivas/reportes/informe-mensual/vista?periodo=…&delegadoId=…
       permiso: coactivas:reportes:leer
/matriz y /etapas quedan como alias de compatibilidad durante la transición y luego se retiran.
```

**Admin (fase 1, lo mínimo para separar por delegado)**
```
GET  /api/v1/admin/coactivas/unidades
POST /api/v1/admin/coactivas/unidades
GET  /api/v1/admin/coactivas/asignaciones?oficina=…&fecha=…     (delegado y unidad vigentes)
POST /api/v1/admin/coactivas/asignaciones   {oficinas[], delegadoId, unidadId, desde, actualizarExpedientes}
       → cierra lo vigente el día anterior y abre lo nuevo
       permiso: admin:coactivas:configurar
```

**Fase 1.5 — corto**
```
GET  /reportes/informe-mensual?periodo=2026-05&anterior=2026-02&tipo=CORTO&delegadoId=…
POST /reportes/informe-mensual/{periodo}/entregar?delegadoId=…&tipo=…   → guarda la foto
```

**Fase 2 — oficios**
```
GET   /api/v1/coactivas/oficios?tipo=&anio=&q=
POST  /api/v1/coactivas/oficios          {tipo, expedienteIds[], fechaProvidencia, objetivo}
        → toma el siguiente número (FOR UPDATE) y liga los expedientes
POST  /api/v1/coactivas/oficios/agrupar  {tipo, fechaProvidencia, oficina?} → propuesta de grupos
PATCH /api/v1/coactivas/oficios/{id}     {nroTramite, fechaEnvio, respuesta…}
PATCH /api/v1/coactivas/oficios/tramites {items:[{oficioId, nroTramite, fechaEnvio}]}   (lote)
POST  /api/v1/coactivas/oficios/importar (xlsx matriz 2025) → vista previa + confirmar
GET   /api/v1/coactivas/expedientes/{id}/oficios
GET/PATCH /api/v1/admin/coactivas/secuencias
```

**Fase 3 — notificaciones de IA**
```
GET  /api/v1/coactivas/expedientes/{id}/notificaciones?estado=SUGERIDO
POST /api/v1/coactivas/notificaciones/confirmar  {ids[], accion: CONFIRMAR|DESCARTAR, correcciones?}
```

---

## c) Plan por fases

Hoy es 7 de diciembre. Objetivo: fase 1 lista hacia el **19 de diciembre**, 1.5 antes de Navidad;
así los 400 procesos de enero entran ya con búsqueda, data e informe por delegado.

### Fase 1 (≈ 8-9 días) — lo útil para enero, casi sin modelo nuevo
1. **Búsqueda por interviniente** (backend 0,5 d, front 0,5 d): devolver `coincidencia` en la bandeja;
   búsqueda sin tildes (`unaccent` o normalizar en Java el término y comparar con `CoactivaTexto.claveNombre`);
   en el front mostrar "Coincide: GARANTE 1 · Juan Pérez · 13xxxxxxxx" bajo el deudor.
2. **Resumen** (front 1 d): cabecera del expediente con tabla compacta de intervinientes (rol, nombre,
   cédula, notificado OPI sí/no). Datos ya vienen en `ExpedienteDetalle.participantes`.
3. **Unidades y vigencias** (V131 parte 1 + backend 1,5 d + admin front 1 d): tablas, backfill, servicio
   `CoactivaAsignacionService.delegadoAl(expediente, fecha)` y `unidadAl(oficina, fecha)`; pantalla de
   asignaciones; cargar la división de Daule.
4. **Data por agencia** (1 d): evolucionar `/control` a `/reportes/data`: agrupar por agencia (y filtro
   por unidad/delegado), N garantes/codeudores (columnas repetidas o una fila por interviniente, según
   duda 1), sin depender del acta.
5. **Informe largo por delegado** (1,5 d): `periodo` + `delegadoId`, delegado/unidad al cierre, etapa con
   `etapaAl`, sin hoja INTERVINIENTES ni AR/AS, ZIP con uno por delegado, permiso de reportes, D y B
   desde la unidad. Pantalla de informes: elegir mes y delegado en vez de oficinas.
6. Tests: `etapaAl` con cortes, resolución de delegado con vigencias (incluida la división de Daule),
   un archivo por delegado, búsqueda por garante.

### Fase 1.5 (≈ 2 días) — informe corto
- `tipo=CORTO` en el mismo endpoint reusando `CoactivaEtapasExcel` (ya tiene títulos dinámicos) con las
  columnas pedidas: operación, juicio, deudor, oficina, etapa, fecha y observación de la última
  actuación; con `anterior=` agrega la etapa al corte anterior desde `coactiva_etapa_historial`.
- Hecho de otra forma (07/12): el informe corto es la vista «Etapas» del informe del mes; la foto se guarda
  por oficina al agregarla (`PUT /reportes/informe-mensual/{id}/oficinas/{oficina}`) y `POST …/entregar` lo cierra.

### Fase 2 (enero, ≈ 6-8 días) — oficios
- V132 (o V131 parte 2): secuencias, oficio, oficio_expediente.
- `CoactivaSecuenciaOficioService.siguiente(tipo, anio)` con `FOR UPDATE`, test de concurrencia con 2 hilos.
- Crear oficio desde la bandeja (selección de juicios) o agrupando por fecha de providencia; la plantilla
  toma `numero_oficio` del oficio en vez de dejarlo manual.
- Pantalla "Trámites SB/SEPS pendientes": lista de oficios enviados sin nº de trámite, captura en lote.
- Importar la matriz de oficios 2025 con vista previa; inicializar `ultimo_numero` de cada secuencia con el
  máximo importado.
- Informe largo: columnas P, Q, R, S, T, U (y V, W, Z, AA si aplica) desde oficios.
- Después: subir el PDF del correo de la SB/SEPS y extraer trámite y fecha con IA (`SUGERIDO`).

### Fase 3 (enero-febrero, ≈ 5-7 días) — notificaciones desde la IA
- Prompt: bloque `actuaciones_detectadas` solo con `RAZON_NOTIFICACION` (persona, acto, medio, boleta,
  fecha ISO + literal, firmada, foja, extracto). Unión de bloques y archivos sin pisar
  (clave tipo + cédula + boleta/fecha), reanálisis reemplaza solo lo de ese archivo.
- Volcado a `coactiva_notificacion` como `SUGERIDO`; boleta sin firma o sin fecha → no válida + tarea
  sugerida de alerta. Nunca tocar filas `CONFIRMADO/CORREGIDO/MANUAL`.
- Semáforo y columna N cuentan solo `CONFIRMADO` y `MANUAL`.
- Confirmación en lote en el expediente y desde la bandeja.
- Medir costo con `ia_log_consumo` antes de activarlo para todos.

### Aparte, en cualquier momento
- Corregir los dos `flujo_coactivas.md` (DATA 2 = embargo de valores).
- Decidir la regla "medidas solo en etapa EMBARGO" (ANALISIS §0.6), que deja vacía la columna O.

---

## d) Dudas abiertas para las abogadas

1. **Data por agencia:** ¿cuántos garantes/codeudores como máximo? ¿Prefieren columnas repetidas
   (GARANTE 1, 2, 3…) como la base Daule, o una fila por persona?
2. **Unidad vs. delegado:** con la división de Daule, ¿hay dos UEC (dos nombres en la columna D) o es la
   misma "UEC Daule" con dos delegados? ¿Bahía, Calceta y Rocafuerte dependen de Portoviejo?
3. **Delegado de un juicio que cambió de delegado a mitad de mes:** ¿va en el informe del delegado
   vigente al cierre (propuesta) o en los dos?
4. **Fecha de la división de Daule** y nº de resolución de cada delegado, para cargar la vigencia.
5. **Informe corto:** ¿la "fecha" es la de la última actuación o la del cambio de etapa? ¿La observación
   la escriben ellas o se toma del motivo del cambio de etapa?
6. **Oficios — secuencia:** ¿se reinicia cada año? ¿Registro de la Propiedad tiene secuencia propia o va
   en "embargo de bienes"? ¿El formato (`0003-2026-MXBM-SB-BANECUADOR B.P.`) es igual para todas?
7. **Matriz de oficios 2025:** ¿trae los números de juicio u operación de cada oficio? Sin eso solo se
   puede cargar el oficio, no ligarlo a los expedientes.
8. **Agrupación:** además de la fecha de providencia, ¿se separan por sucursal o por delegado?
9. **Trámite distinto por juicio en un mismo oficio** (pasa en 3 oficios del Excel): ¿error de digitación
   o caso real?
10. **Boleta sin firma o sin fecha:** ¿se cuenta como "no notificado" en la columna N o se deja vacía hasta
    regularizar?
11. Siguen abiertas del análisis del 03/12 (§5): 1 (columnas obligatorias), 2 (alcance 281 vs 843),
    4 (valores de relleno), 5-7, 9, 12, 13, 16-20.
