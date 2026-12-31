package com.lexia.api.modules.expedientes.coactivas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaDocumentoDraft;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaDocumentoDraftRepository;
import io.zonky.test.db.postgres.embedded.EmbeddedPostgres;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.hibernate.cfg.Configuration;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;

/**
 * V155: documentos de honorarios de varios abonos, con sus consultas JPA. Postgres embebido.
 * Ejecutar con {@code mvnw test -Dtest=CoactivaV155MigrationIT}.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CoactivaV155MigrationIT {

  private static final UUID TENANT = UUID.fromString("b1000000-0000-7000-8000-000000000001");
  private static final String BASE = "lexia_v155";
  private static final String PROVIDENCIA = "honorarios-abono-providencia";

  private final UUID expediente = UUID.randomUUID();
  private final UUID plantilla = UUID.randomUUID();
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
  void variosAbonosCompartenUnBorradorSinTocarLosAnteriores() throws Exception {
    flyway("154").migrate();
    UUID anterior = UUID.randomUUID();
    UUID abonoAnterior = UUID.randomUUID();
    try (Connection db = conectar(); Statement st = db.createStatement()) {
      st.execute("SET session_replication_role = replica");
      insertar(st, anterior, "NULL");
      insertar(st, UUID.randomUUID(), "'" + abonoAnterior + "'");
    }

    flyway("155").migrate();

    try (Connection db = conectar(); Statement st = db.createStatement()) {
      assertEquals("2", uno(st, "SELECT count(*) FROM app.coactiva_documento_draft"));
      // Sigue habiendo un solo borrador general por tipo.
      st.execute("SET session_replication_role = replica");
      SQLException dup =
          assertThrows(SQLException.class, () -> insertar(st, UUID.randomUUID(), "NULL"));
      assertEquals("23505", dup.getSQLState());
      assertEquals(
          "true",
          uno(st, "SELECT relrowsecurity::text FROM pg_class WHERE oid = 'app.coactiva_documento_draft_abono'::regclass"));
    }

    UUID a = UUID.randomUUID();
    UUID b = UUID.randomUUID();
    Set<UUID> juntos = Set.of(a, b);
    try (EntityManagerFactory emf = jpa()) {
      EntityManager em = emf.createEntityManager();
      var repo = new JpaRepositoryFactory(em).getRepository(CoactivaDocumentoDraftRepository.class);
      em.getTransaction().begin();
      em.createNativeQuery("SET LOCAL session_replication_role = replica").executeUpdate();
      CoactivaDocumentoDraft grupo =
          CoactivaDocumentoDraft.crear(TENANT, expediente, plantilla, PROVIDENCIA, null, juntos);
      repo.save(grupo);
      em.flush();
      em.clear();

      // El general y el del grupo no se confunden.
      assertEquals(
          anterior,
          repo.findByTenantIdAndExpedienteIdAndActuacionTipoAndAbonoIdIsNullAndAbonosClaveIsNull(
                  TENANT, expediente, PROVIDENCIA)
              .orElseThrow()
              .getId());
      CoactivaDocumentoDraft leido =
          repo.findByTenantIdAndExpedienteIdAndActuacionTipoAndAbonosClave(
                  TENANT, expediente, PROVIDENCIA, CoactivaDocumentoDraft.clave(juntos))
              .orElseThrow();
      assertEquals(juntos, leido.getAbonoIds());
      assertTrue(repo.abonosEmitidos(TENANT, expediente).isEmpty());

      leido.marcarListo(UUID.randomUUID());
      CoactivaDocumentoDraft individual =
          repo.findByTenantIdAndExpedienteIdAndActuacionTipoAndAbonoId(
                  TENANT, expediente, PROVIDENCIA, abonoAnterior)
              .orElseThrow();
      individual.marcarListo(UUID.randomUUID());
      em.flush();
      em.clear();
      assertEquals(
          Map.of(a, juntos, b, juntos, abonoAnterior, Set.of(abonoAnterior)),
          repo.abonosEmitidos(TENANT, expediente));
      em.getTransaction().commit();
      em.close();
    }

    // Con el rol de la aplicación, cada tenant ve solo lo suyo.
    try (Connection db = conectar(); Statement st = db.createStatement()) {
      st.execute("SET ROLE lexia_app");
      st.execute("SET app.current_tenant_id = '" + TENANT + "'");
      assertEquals("2", uno(st, "SELECT count(*) FROM app.coactiva_documento_draft_abono"));
      st.execute("SET app.current_tenant_id = '" + UUID.randomUUID() + "'");
      assertEquals("0", uno(st, "SELECT count(*) FROM app.coactiva_documento_draft_abono"));
    }
  }

  private void insertar(Statement st, UUID id, String abono) throws SQLException {
    st.execute(
        """
        INSERT INTO app.coactiva_documento_draft
          (id, tenant_id, expediente_id, plantilla_id, actuacion_tipo, abono_id)
        VALUES ('%s', '%s', '%s', '%s', '%s', %s)"""
            .formatted(id, TENANT, expediente, plantilla, PROVIDENCIA, abono));
  }

  private EntityManagerFactory jpa() {
    return new Configuration()
        .addAnnotatedClass(CoactivaDocumentoDraft.class)
        .setProperty("hibernate.connection.url", url())
        .setProperty("hibernate.connection.username", "postgres")
        .buildSessionFactory();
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
    return postgres.getDatabase("postgres", BASE).getConnection();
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
