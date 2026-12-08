package com.lexia.api.modules.expedientes.ejd;



import java.util.HashMap;

import java.util.List;

import java.util.Locale;

import java.util.Map;

import java.util.UUID;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;

import org.springframework.stereotype.Service;

import org.springframework.transaction.annotation.Transactional;
import com.lexia.api.modules.expedientes.caso.CaseException;
import com.lexia.api.modules.expedientes.caso.CaseExceptionRepository;
import com.lexia.api.modules.expedientes.caso.CaseValidation;
import com.lexia.api.modules.expedientes.caso.CaseValidationRepository;
import com.lexia.api.modules.expedientes.caso.CaseWorkflowTypes;
import com.lexia.api.modules.expedientes.caso.LegalCase;



@Service

@ConditionalOnProperty(name = "lexia.auth.enabled", havingValue = "true")

public class EjdCaseExceptionSyncService {



  private static final String TYPE_VALIDATION = "VALIDATION_FAIL";



  private final CaseExceptionRepository exceptions;

  private final CaseValidationRepository validations;



  public EjdCaseExceptionSyncService(

      CaseExceptionRepository exceptions, CaseValidationRepository validations) {

    this.exceptions = exceptions;

    this.validations = validations;

  }



  @Transactional

  public void syncForCase(LegalCase legalCase) {

    if (legalCase == null || !CaseWorkflowTypes.isOrchestrated(legalCase.getCaseType())) {

      return;

    }

    UUID tenantId = legalCase.getTenantId();

    UUID caseId = legalCase.getId();

    UUID owner = legalCase.getResponsibleMembershipId();



    List<CaseValidation> rows =

        validations.findByCaseIdAndTenantIdOrderByCreatedAtAsc(caseId, tenantId);

    Map<String, CaseException> abiertas = new HashMap<>();

    for (CaseException row :

        exceptions.findByCaseIdAndTenantIdAndExceptionTypeAndStatus(
            caseId, tenantId, TYPE_VALIDATION, "OPEN")) {

      abiertas.putIfAbsent(row.getTitle(), row);

    }

    for (CaseValidation validation : rows) {

      String title = validation.getLabel() != null ? validation.getLabel().trim() : "Validación";

      if ("FAIL".equals(validation.getResult())) {

        openOrRefreshValidationException(

            tenantId, caseId, owner, title, validation.getEvidence(), severityFor(title), abiertas);

      } else if ("PASS".equals(validation.getResult())) {

        CaseException row = abiertas.remove(title);

        if (row != null) {

          row.resolve("Cierre automático: la validación volvió a «Cumple».");

          exceptions.save(row);

        }

      }

    }

  }



  private void openOrRefreshValidationException(

      UUID tenantId,

      UUID caseId,

      UUID owner,

      String title,

      String evidence,

      String severity,

      Map<String, CaseException> abiertas) {

    CaseException existing = abiertas.get(title);

    if (existing != null) {

      existing.refreshEvidence(evidence != null ? evidence : existing.getEvidence());

      exceptions.save(existing);

      return;

    }

    CaseException nueva =

        CaseException.openFromValidation(

            tenantId,

            caseId,

            owner,

            title,

            evidence != null ? evidence : "—",

            severity);

    exceptions.save(nueva);

    abiertas.put(title, nueva);

  }



  private static String severityFor(String validationLabel) {

    String label = validationLabel.toLowerCase(Locale.ROOT);

    if (label.contains("jurídica") || label.contains("juridica") || label.contains("v6")) {

      return "ALTA";

    }

    if (label.contains("v5") || label.contains("cruzada")) {

      return "MEDIA";

    }

    return "MEDIA";

  }

}

