package com.lexia.api.modules.expedientes.caso;

import jakarta.persistence.EntityManager;
import java.util.StringJoiner;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Consulta agregada de la huella de evaluación. Corre en una transacción propia (REQUIRES_NEW):
 * un fallo aquí no marca como rollback-only la transacción del GET, y el GET evalúa normalmente.
 * Hereda el tenant del hilo: RlsConnectionProvider aplica set_config en la conexión nueva.
 */
@Component
@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")
public class HuellaCasoConsulta {

  // CAST en vez de :: para no chocar con los parámetros con nombre de Hibernate.
  private static final String SQL =
      """
      SELECT
        (SELECT CAST(c.updated_at AS text) || '|' || COALESCE(c.status, '') || '|'
             || COALESCE(CAST(c.current_stage_id AS text), '') || '|'
             || COALESCE(c.product_code, '') || '|' || COALESCE(c.operation_type_code, '') || '|'
             || COALESCE(c.ingestion_mode, '') || '|'
             || COALESCE(CAST(c.process_definition_id AS text), '') || '|'
             || COALESCE(CAST(c.responsible_membership_id AS text), '')
           FROM app.legal_case c WHERE c.id = :caso AND c.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(d.id AS text) || '|' || CAST(d.updated_at AS text) || '|'
             || COALESCE(d.doc_type, '') || '|' || COALESCE(d.name, '') || '|'
             || COALESCE(CAST(d.compareciente_id AS text), '') || '|'
             || COALESCE(CAST(d.deleted_at AS text), ''), ',' ORDER BY d.id))
           FROM app.document d WHERE d.case_id = :caso AND d.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(v.id AS text) || '|' || COALESCE(v.status, '') || '|'
             || CAST(v.version_no AS text), ',' ORDER BY v.id))
           FROM app.document_version v
           WHERE v.tenant_id = :tenant
             AND v.document_id IN (SELECT d.id FROM app.document d
                                   WHERE d.case_id = :caso AND d.tenant_id = :tenant)),
        (SELECT md5(string_agg(CAST(e.id AS text) || '|' || COALESCE(e.field_label, '') || '|'
             || COALESCE(e.field_value, ''), ',' ORDER BY e.id))
           FROM app.extracted_data e WHERE e.case_id = :caso AND e.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(w.id AS text) || '|' || CAST(w.updated_at AS text) || '|'
             || COALESCE(w.canton, '') || '|' || COALESCE(w.municipality, '') || '|'
             || COALESCE(w.product_code, '') || '|' || COALESCE(CAST(w.deleted_at AS text), ''),
             ',' ORDER BY w.id))
           FROM app.writing_file w WHERE w.case_id = :caso AND w.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(s.id AS text) || '|' || COALESCE(s.status, '') || '|'
             || CAST(s.updated_at AS text), ',' ORDER BY s.id))
           FROM app.title_study s
           WHERE s.tenant_id = :tenant
             AND s.writing_file_id IN (SELECT w.id FROM app.writing_file w
                                       WHERE w.case_id = :caso AND w.tenant_id = :tenant)),
        (SELECT md5(string_agg(CAST(o.id AS text) || '|' || COALESCE(o.status, '') || '|'
             || COALESCE(o.detail, ''), ',' ORDER BY o.id))
           FROM app.title_observation o
           WHERE o.tenant_id = :tenant
             AND o.title_study_id IN (
               SELECT s.id FROM app.title_study s
               WHERE s.tenant_id = :tenant
                 AND s.writing_file_id IN (SELECT w.id FROM app.writing_file w
                                           WHERE w.case_id = :caso AND w.tenant_id = :tenant))),
        (SELECT md5(string_agg(CAST(p.id AS text) || '|' || COALESCE(p.kind, '') || '|'
             || COALESCE(p.display_name, '') || '|' || COALESCE(CAST(p.deleted_at AS text), ''),
             ',' ORDER BY p.id))
           FROM app.case_party p WHERE p.case_id = :caso AND p.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(s.id AS text) || '|' || CAST(s.stage_def_id AS text) || '|'
             || COALESCE(s.status, '') || '|' || COALESCE(CAST(s.started_at AS text), '') || '|'
             || COALESCE(CAST(s.completed_at AS text), ''), ',' ORDER BY s.id))
           FROM app.case_stage s WHERE s.case_id = :caso AND s.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(g.id AS text) || '|' || COALESCE(g.result, '') || '|'
             || CAST(g.gate_def_id AS text), ',' ORDER BY g.id))
           FROM app.case_gate g WHERE g.case_id = :caso AND g.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(x.id AS text) || '|' || COALESCE(x.status, '') || '|'
             || CAST(x.updated_at AS text) || '|' || COALESCE(x.resolution, ''), ',' ORDER BY x.id))
           FROM app.case_exception x WHERE x.case_id = :caso AND x.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(v.id AS text) || '|' || COALESCE(v.code, '') || '|'
             || COALESCE(CAST(v.rule_def_id AS text), '') || '|' || CAST(v.sort_order AS text) || '|'
             || CAST(v.active AS text), ',' ORDER BY v.id))
           FROM app.validation_def v
           WHERE v.process_definition_id = :proceso AND v.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(r.id AS text) || '|' || COALESCE(r.code, '') || '|'
             || CAST(r.version AS text) || '|' || COALESCE(r.status, '') || '|'
             || md5(COALESCE(r.body, '')), ',' ORDER BY r.id))
           FROM app.rule_def r
           WHERE r.tenant_id = :tenant
             AND r.id IN (SELECT v.rule_def_id FROM app.validation_def v
                          WHERE v.process_definition_id = :proceso AND v.tenant_id = :tenant)),
        (SELECT md5(string_agg(CAST(g.id AS text) || '|' || COALESCE(g.code, '') || '|'
             || CAST(g.sort_order AS text) || '|' || COALESCE(g.question, '') || '|'
             || CAST(g.active AS text) || '|' || CAST(g.mandatory AS text), ',' ORDER BY g.id))
           FROM app.gate_def g WHERE g.process_definition_id = :proceso AND g.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(k.id AS text) || '|' || k.condicion || '|'
             || CAST(k.confirmada AS text) || '|' || CAST(k.descartada AS text) || '|'
             || CAST(k.updated_at AS text), ',' ORDER BY k.id))
           FROM app.expediente_condicion k
           WHERE k.expediente_id = :caso AND k.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(p.id AS text) || '|' || p.parte || '|' || p.rol || '|'
             || CAST(p.orden AS text) || '|' || p.nombres || '|' || COALESCE(p.identificacion, '')
             || '|' || CAST(p.updated_at AS text), ',' ORDER BY p.id))
           FROM app.expediente_compareciente p
           WHERE p.expediente_id = :caso AND p.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(r.id AS text) || '|' || r.product_code || '|'
             || r.document_type_code || '|' || CAST(r.is_mandatory AS text) || '|'
             || CAST(r.max_validity_days AS text) || '|' || r.canton || '|'
             || COALESCE(r.description, '') || '|' || CAST(r.sort_order AS text) || '|'
             || COALESCE(r.condicion, '') || '|' || CAST(r.por_persona AS text) || '|'
             || COALESCE(r.rol_persona, '') || '|' || CAST(r.esencial AS text), ',' ORDER BY r.id))
           FROM app.document_requirement r WHERE r.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(o.id AS text) || '|' || o.operation_code || '|'
             || o.document_type_code || '|' || CAST(o.sort_order AS text) || '|'
             || COALESCE(CAST(o.deprecated_at AS text), ''), ',' ORDER BY o.id))
           FROM app.ejd_operation_document_req o WHERE o.tenant_id = :tenant),
        (SELECT md5(string_agg(CAST(e.id AS text) || '|' || e.document_type_code || '|'
             || CAST(e.sort_order AS text), ',' ORDER BY e.id))
           FROM app.ecd_document_req e WHERE e.tenant_id = :tenant)
      """;

  private final EntityManager em;

  public HuellaCasoConsulta(EntityManager em) {
    this.em = em;
  }

  /** Partes de la huella unidas con «|». Un error aquí no afecta a la transacción del llamador. */
  @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
  public String calcular(UUID tenantId, UUID caseId, UUID processDefinitionId) {
    Object[] partes =
        (Object[])
            em.createNativeQuery(SQL)
                .setParameter("tenant", tenantId)
                .setParameter("caso", caseId)
                .setParameter("proceso", processDefinitionId)
                .getSingleResult();
    StringJoiner huella = new StringJoiner("|");
    for (Object parte : partes) {
      huella.add(String.valueOf(parte));
    }
    return huella.toString();
  }
}
