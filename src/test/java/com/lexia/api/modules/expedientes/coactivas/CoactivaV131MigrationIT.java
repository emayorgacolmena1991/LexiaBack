package com.lexia.api.modules.expedientes.coactivas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;

/**
 * V131-V134: unidades, vigencias, vistas, informe mensual por oficina y oficios. Postgres embebido.
 * Ejecutar con {@code mvnw test -Dtest=CoactivaV131MigrationIT}.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CoactivaV131MigrationIT {

  private static final String TENANT = "b1000000-0000-7000-8000-000000000001";
  private static final String BASE = "lexia_v131";

  private EmbeddedPostgres postgres;

  @BeforeAll
  void arrancar() throws Exception {
    postgres = EmbeddedPostgres.builder().start();
    try (Connection admin = postgres.getPostgresDatabase().getConnection();
        Statement st = admin.createStatement()) {
      st.execute(
          "CREATE ROLE lexia_migrator LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOINHERIT NOBYPASSRLS");
      st.execute("CREATE ROLE lexia_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE INHERIT NOBYPASSRLS");
      st.execute(
          "CREATE ROLE lexia_readonly LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE INHERIT NOBYPASSRLS");
      st.execute("CREATE DATABASE " + BASE + " OWNER lexia_migrator ENCODING 'UTF8' TEMPLATE template0");
    }
  }

  @AfterAll
  void cerrar() throws Exception {
    if (postgres != null) {
      postgres.close();
    }
  }

  @Test
  void v131ConservaAsignacionesYSiembraUnidades() throws Exception {
    flyway("130").migrate();
    String delegadoConFecha;
    String delegadoSinFecha;
    try (Connection db = conectar(); Statement st = db.createStatement()) {
      delegadoConFecha = uno(st, """
          INSERT INTO app.coactiva_delegado (tenant_id, nombre, vigente_desde)
          VALUES ('%s', 'Delegado Daule', DATE '2025-03-01') RETURNING id""".formatted(TENANT));
      delegadoSinFecha = uno(st, """
          INSERT INTO app.coactiva_delegado (tenant_id, nombre)
          VALUES ('%s', 'Delegado Manta') RETURNING id""".formatted(TENANT));
      st.execute("""
          INSERT INTO app.coactiva_delegado_oficina (tenant_id, delegado_id, oficina_codigo) VALUES
            ('%1$s', '%2$s', 'DAULE'), ('%1$s', '%3$s', 'MANTA'), ('%1$s', '%3$s', 'BAHIA')"""
          .formatted(TENANT, delegadoConFecha, delegadoSinFecha));
    }

    flyway("131").migrate();

    try (Connection db = conectar(); Statement st = db.createStatement()) {
      // Las asignaciones siguen, vigentes desde la delegación (o desde 2000) y abiertas.
      assertEquals("2025-03-01", uno(st, "SELECT vigente_desde FROM app.coactiva_delegado_oficina WHERE oficina_codigo = 'DAULE'"));
      assertEquals("2000-01-01", uno(st, "SELECT vigente_desde FROM app.coactiva_delegado_oficina WHERE oficina_codigo = 'MANTA'"));
      assertEquals("3", uno(st, "SELECT count(*) FROM app.coactiva_delegado_oficina WHERE vigente_hasta IS NULL AND id IS NOT NULL"));

      // Una unidad por cada UEC, con su agencia; Bahía queda sin unidad.
      assertEquals("6", uno(st, "SELECT count(*) FROM app.coactiva_unidad WHERE tenant_id = '" + TENANT + "'"));
      assertEquals("DAULE", uno(st, """
          SELECT u.codigo FROM app.coactiva_unidad_oficina uo JOIN app.coactiva_unidad u ON u.id = uo.unidad_id
          WHERE uo.oficina_codigo = 'DAULE' AND uo.vigente_hasta IS NULL"""));
      assertEquals("0", uno(st, "SELECT count(*) FROM app.coactiva_unidad_oficina WHERE oficina_codigo = 'BAHIA'"));

      // El INSERT que hace hoy JPA (sin las columnas nuevas) sigue funcionando.
      st.execute("INSERT INTO app.coactiva_delegado_oficina (tenant_id, delegado_id, oficina_codigo) VALUES ('%s', '%s', 'CHONE')"
          .formatted(TENANT, delegadoConFecha));

      // Dos asignaciones abiertas al mismo par: no.
      SQLException dup = assertThrows(SQLException.class, () -> st.execute(
          "INSERT INTO app.coactiva_delegado_oficina (tenant_id, delegado_id, oficina_codigo) VALUES ('%s', '%s', 'DAULE')"
              .formatted(TENANT, delegadoConFecha)));
      assertEquals("23505", dup.getSQLState());

      // Cerrar y volver a abrir (el delegado regresa a la agencia): sí.
      st.execute("UPDATE app.coactiva_delegado_oficina SET vigente_hasta = DATE '2026-12-04' WHERE oficina_codigo = 'DAULE'");
      st.execute("""
          INSERT INTO app.coactiva_delegado_oficina (tenant_id, delegado_id, oficina_codigo, vigente_desde)
          VALUES ('%s', '%s', 'DAULE', DATE '2026-12-05')""".formatted(TENANT, delegadoConFecha));

      // Hasta antes que desde: no.
      SQLException fechas = assertThrows(SQLException.class, () -> st.execute(
          "UPDATE app.coactiva_delegado_oficina SET vigente_hasta = DATE '1999-01-01' WHERE oficina_codigo = 'MANTA'"));
      assertEquals("23514", fechas.getSQLState());

      // Una sola unidad abierta por agencia.
      SQLException unidad = assertThrows(SQLException.class, () -> st.execute("""
          INSERT INTO app.coactiva_unidad_oficina (tenant_id, unidad_id, oficina_codigo, vigente_desde)
          SELECT tenant_id, id, 'DAULE', DATE '2026-12-05' FROM app.coactiva_unidad WHERE codigo = 'MANTA'"""));
      assertEquals("23505", unidad.getSQLState());

      // RLS activa en las tablas nuevas.
      assertEquals("3", uno(st, """
          SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
          WHERE n.nspname = 'app' AND c.relrowsecurity
            AND c.relname IN ('coactiva_unidad', 'coactiva_unidad_oficina', 'coactiva_informe_mensual')"""));
    }

    // V132: vistas guardadas del informe, una por nombre y usuario.
    flyway("132").migrate();
    try (Connection db = conectar(); Statement st = db.createStatement()) {
      String vista = "INSERT INTO app.coactiva_informe_vista (tenant_id, user_id, nombre, columnas) VALUES ('%s', '%s', 'Mi vista', '%s')";
      String usuario = "c1000000-0000-7000-8000-000000000001";
      st.execute(vista.formatted(TENANT, usuario, "A,C,E,J,AR"));
      SQLException dup = assertThrows(SQLException.class, () -> st.execute(vista.formatted(TENANT, usuario, "A")));
      assertEquals("23505", dup.getSQLState());
      SQLException mal = assertThrows(SQLException.class,
          () -> st.execute(vista.formatted(TENANT, "c1000000-0000-7000-8000-000000000002", "A;DROP")));
      assertEquals("23514", mal.getSQLState());
      assertEquals("true", uno(st, "SELECT relrowsecurity::text FROM pg_class WHERE relname = 'coactiva_informe_vista'"));
    }

    // V133: el informe de la V131 (vacío) pasa a ser uno por mes para el estudio, oficina por oficina.
    flyway("133").migrate();
    try (Connection db = conectar(); Statement st = db.createStatement()) {
      // Un informe por mes para todo el estudio; cada oficina una sola vez por informe.
      String informeId = uno(st, "INSERT INTO app.coactiva_informe_mensual (tenant_id, periodo) VALUES ('%s', '2026-11') RETURNING id"
          .formatted(TENANT));
      SQLException mes = assertThrows(SQLException.class, () -> st.execute(
          "INSERT INTO app.coactiva_informe_mensual (tenant_id, periodo) VALUES ('%s', '2026-11')".formatted(TENANT)));
      assertEquals("23505", mes.getSQLState());
      String oficina = "INSERT INTO app.coactiva_informe_oficina (tenant_id, informe_id, oficina_codigo, filas, total) VALUES ('%s', '%s', 'MANTA', '[]', 0)";
      st.execute(oficina.formatted(TENANT, informeId));
      SQLException repetida = assertThrows(SQLException.class, () -> st.execute(oficina.formatted(TENANT, informeId)));
      assertEquals("23505", repetida.getSQLState());
      // Entregado sin fecha de entrega: no.
      SQLException sinFecha = assertThrows(SQLException.class, () -> st.execute(
          "UPDATE app.coactiva_informe_mensual SET estado = 'ENTREGADO' WHERE id = '%s'".formatted(informeId)));
      assertEquals("23514", sinFecha.getSQLState());
      // Borrar el informe borra sus oficinas.
      st.execute("DELETE FROM app.coactiva_informe_mensual WHERE id = '%s'".formatted(informeId));
      assertEquals("0", uno(st, "SELECT count(*) FROM app.coactiva_informe_oficina"));

      assertEquals("2", uno(st, """
          SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
          WHERE n.nspname = 'app' AND c.relrowsecurity
            AND c.relname IN ('coactiva_informe_mensual', 'coactiva_informe_oficina')"""));
    }

    // V134: oficios. Repetidos permitidos en lo importado, no en lo que emite Lexia.
    flyway("134").migrate();
    try (Connection db = conectar(); Statement st = db.createStatement()) {
      String importado = """
          INSERT INTO app.coactiva_oficio (tenant_id, tipo, anio, secuencial, numero, numero_normalizado, origen, clave_importacion, sucursal_texto)
          VALUES ('%s', 'SB', 2026, 1, '0001-2026-MXBM-SB-BANECUADOR B.P.', '0001-2026-MXBM-SB-BANECUADOR B.P.', 'IMPORTADO', '%s', '%s')
          RETURNING id""";
      String id = uno(st, importado.formatted(TENANT, "SB|0001|PORTOVIEJO|1", "PORTOVIEJO"));
      uno(st, importado.formatted(TENANT, "SB|0001|MANTA|1", "MANTA"));
      SQLException mismaClave = assertThrows(SQLException.class, () -> st.execute(importado.formatted(TENANT, "SB|0001|MANTA|1", "MANTA")));
      assertEquals("23505", mismaClave.getSQLState());
      SQLException sinClave = assertThrows(SQLException.class, () -> st.execute("""
          INSERT INTO app.coactiva_oficio (tenant_id, tipo, anio, secuencial, numero, numero_normalizado, origen)
          VALUES ('%s', 'SB', 2026, 2, 'x', 'x', 'IMPORTADO')""".formatted(TENANT)));
      assertEquals("23514", sinClave.getSQLState());
      String lexia = """
          INSERT INTO app.coactiva_oficio (tenant_id, tipo, anio, secuencial, numero, numero_normalizado, origen)
          VALUES ('%s', 'SB', 2026, 40, '0040', '0040', 'LEXIA')""".formatted(TENANT);
      st.execute(lexia);
      SQLException repetidoLexia = assertThrows(SQLException.class, () -> st.execute(lexia));
      assertEquals("23505", repetidoLexia.getSQLState());

      // Líneas de embargo se borran con su oficio.
      st.execute("INSERT INTO app.coactiva_oficio_embargo (tenant_id, oficio_id, monto) VALUES ('%s', '%s', 116.76)".formatted(TENANT, id));
      st.execute("DELETE FROM app.coactiva_oficio WHERE id = '%s'".formatted(id));
      assertEquals("0", uno(st, "SELECT count(*) FROM app.coactiva_oficio_embargo"));

      // Secuencia: la misma sentencia que usa CoactivaOficioRepository.reservar.
      String reservar = """
          INSERT INTO app.coactiva_oficio_secuencia AS s (tenant_id, tipo, anio, ultimo)
          VALUES ('%s', 'SEPS', 2026, GREATEST(39, 0) + 1)
          ON CONFLICT (tenant_id, tipo, anio)
          DO UPDATE SET ultimo = GREATEST(s.ultimo, 39) + 1, actualizado_at = now()
          RETURNING ultimo""".formatted(TENANT);
      assertEquals("40", uno(st, reservar));
      assertEquals("41", uno(st, reservar));

      // Siglas y entidad del estudio, y las agencias nuevas con su unidad.
      assertEquals("MXBM", uno(st, "SELECT param_value FROM app.tenant_parameter WHERE tenant_id = '%s' AND param_key = 'coactivas_oficio_siglas'".formatted(TENANT)));
      assertEquals("BANECUADOR B.P.", uno(st, "SELECT param_value FROM app.tenant_parameter WHERE tenant_id = '%s' AND param_key = 'coactivas_oficio_entidad'".formatted(TENANT)));
      assertEquals("CHONE", uno(st, """
          SELECT u.codigo FROM app.coactiva_unidad_oficina uo JOIN app.coactiva_unidad u ON u.id = uo.unidad_id
          WHERE uo.tenant_id = '%s' AND uo.oficina_codigo = 'EL_CARMEN' AND uo.vigente_hasta IS NULL""".formatted(TENANT)));
      assertEquals("MANTA", uno(st, """
          SELECT u.codigo FROM app.coactiva_unidad_oficina uo JOIN app.coactiva_unidad u ON u.id = uo.unidad_id
          WHERE uo.tenant_id = '%s' AND uo.oficina_codigo = 'JIPIJAPA'""".formatted(TENANT)));
      assertEquals("PEDERNALES", uno(st, """
          SELECT u.codigo FROM app.coactiva_unidad_oficina uo JOIN app.coactiva_unidad u ON u.id = uo.unidad_id
          WHERE uo.tenant_id = '%s' AND uo.oficina_codigo = 'FLAVIO_ALFARO'""".formatted(TENANT)));

      assertEquals("4", uno(st, """
          SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
          WHERE n.nspname = 'app' AND c.relrowsecurity
            AND c.relname IN ('coactiva_oficio', 'coactiva_oficio_expediente', 'coactiva_oficio_embargo', 'coactiva_oficio_secuencia')"""));
    }

    // V135: validación del checklist. Una por ítem y expediente; origen IA o MANUAL.
    flyway("135").migrate();
    try (Connection db = conectar(); Statement st = db.createStatement()) {
      String caso = uno(st, """
          INSERT INTO app.legal_case (tenant_id, code, case_type, vertical, subject)
          VALUES ('%s', 'CHK-1', 'ECD', 'COACTIVA', 'Prueba checklist') RETURNING id""".formatted(TENANT));
      String exp = uno(st, """
          INSERT INTO app.coactiva_expediente (tenant_id, case_id, nro_juicio)
          VALUES ('%s', '%s', 'CHK-1') RETURNING id""".formatted(TENANT, caso));
      String validacion = """
          INSERT INTO app.coactiva_checklist_validacion (tenant_id, expediente_id, item_codigo, origen, validado_por)
          VALUES ('%s', '%s', 'LIQUIDACION', '%s', '%s')""";
      String usuario = "d1000000-0000-7000-8000-000000000001";
      st.execute(validacion.formatted(TENANT, exp, "IA", usuario));
      SQLException repetida = assertThrows(SQLException.class, () -> st.execute(validacion.formatted(TENANT, exp, "MANUAL", usuario)));
      assertEquals("23505", repetida.getSQLState());
      SQLException origenMalo = assertThrows(SQLException.class, () -> st.execute(validacion.formatted(TENANT, exp, "OTRO", usuario).replace("'LIQUIDACION'", "'RESPUESTA_ENTIDAD'")));
      assertEquals("23514", origenMalo.getSQLState());
      assertEquals("1", uno(st, "SELECT count(*) FROM app.coactiva_checklist_validacion WHERE expediente_id = '%s'".formatted(exp)));
      assertEquals("2", uno(st, """
          SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
          WHERE n.nspname = 'app' AND c.relrowsecurity AND c.relname IN ('coactiva_checklist_validacion', 'coactiva_oficio')"""));
    }
  }

  private Flyway flyway(String target) {
    return Flyway.configure()
        .dataSource(url(), "lexia_migrator", "")
        .defaultSchema("public")
        .schemas("public", "control", "app")
        .locations("classpath:db/migration")
        .target(target)
        .load();
  }

  private Connection conectar() throws SQLException {
    return DriverManager.getConnection(url(), "lexia_migrator", "");
  }

  private String url() {
    return "jdbc:postgresql://localhost:" + postgres.getPort() + "/" + BASE;
  }

  private static String uno(Statement st, String sql) throws SQLException {
    try (ResultSet rs = st.executeQuery(sql)) {
      rs.next();
      return rs.getString(1);
    }
  }
}
