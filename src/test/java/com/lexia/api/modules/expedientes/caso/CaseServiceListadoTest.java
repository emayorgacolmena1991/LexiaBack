package com.lexia.api.modules.expedientes.caso;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyIterable;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.expedientes.caso.ExpedienteDtos.CaseSummaryPage;
import com.lexia.api.modules.expedientes.escrituracion.secuencial.ExpedienteEstadoService;
import com.lexia.api.modules.expedientes.escrituracion.secuencial.ExpedienteEstadoService.EtapaOperativa;
import com.lexia.api.modules.expedientes.proceso.ProcessStageDefRepository;
import com.lexia.api.modules.expedientes.sla.SlaCalendarService;
import com.lexia.api.modules.identity.AppUser;
import com.lexia.api.modules.identity.AppUserRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.identity.Membership;
import com.lexia.api.modules.identity.MembershipRepository;
import com.lexia.api.modules.tenancy.TenantParameterService;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;

/** Bandeja de expedientes: etapa y responsable en lote, sin consultas por fila. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class CaseServiceListadoTest {

  @Mock private LegalCaseRepository legalCases;
  @Mock private AuthorizationService authorization;
  @Mock private TenantParameterService tenantParameters;
  @Mock private SlaCalendarService slaCalendar;
  @Mock private MembershipRepository memberships;
  @Mock private AppUserRepository users;
  @Mock private CasePartyRepository caseParties;
  @Mock private CaseStageRepository caseStages;
  @Mock private ProcessStageDefRepository stageDefs;
  @Mock private CaseBootstrapService bootstrap;
  @Mock private ExpedienteEstadoService expedienteEstado;
  @Mock private CaseGateRepository caseGates;
  @Mock private EstatusProcesoRepository estatusRepo;
  @Mock private EstatusEtapaRepository etapasRepo;
  @Mock private com.lexia.api.modules.expedientes.reglas.ProductoBiessService productos;

  private final UUID tenant = UUID.randomUUID();
  private AppUser ana;
  private AppUser luis;
  private Membership membresiaAna;
  private Membership membresiaLuis;
  private LegalCase a;
  private LegalCase b;
  private LegalCase c;

  @BeforeEach
  void preparar() {
    ana = AppUser.create("ana.ruiz@lexia.test", "Ana Ruiz");
    luis = AppUser.create("luis.paz@lexia.test", "Luis Paz");
    membresiaAna = Membership.invited(ana.getId(), tenant);
    membresiaLuis = Membership.invited(luis.getId(), tenant);
    a = caso("LEX-A", membresiaAna.getId());
    b = caso("LEX-B", membresiaLuis.getId());
    c = caso("LEX-C", membresiaAna.getId());

    AuthContext.set(new AuthPrincipal(ana.getId(), UUID.randomUUID(), tenant, membresiaAna.getId()));
    when(memberships.findAllById(anyIterable())).thenReturn(List.of(membresiaAna, membresiaLuis));
    when(users.findAllById(anyIterable())).thenReturn(List.of(ana, luis));
  }

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  @Test
  void paginaSinFiltroResuelveResponsablesEnLoteYEtapaUnaVez() {
    when(legalCases.findAll(any(Specification.class), any(Pageable.class)))
        .thenReturn(new PageImpl<>(List.of(a, b, c), PageRequest.of(0, 20), 3));
    when(expedienteEstado.etapasOperativasDeCasos(anyCollection(), eq(tenant)))
        .thenReturn(etapas(a, "e1", "Recepción e ingesta", b, "e2", "Estudio de título", c, "notary", "Notaría"));

    CaseSummaryPage page = servicio().listCasesPage(null, null, null, null, null, null, null, null, false, 0, 20);

    assertThat(page.content()).extracting(fila -> fila.code())
        .containsExactly("LEX-A", "LEX-B", "LEX-C");
    assertThat(page.content()).extracting(fila -> fila.responsibleName())
        .containsExactly("Ana Ruiz", "Luis Paz", "Ana Ruiz");
    assertThat(page.content()).extracting(fila -> fila.stageCode())
        .containsExactly("e1", "e2", "notary");
    verify(memberships, times(1)).findAllById(anyIterable());
    verify(users, times(1)).findAllById(anyIterable());
    verify(memberships, never()).findById(any());
    verify(users, never()).findById(any());
    verify(expedienteEstado, times(1)).etapasOperativasDeCasos(anyCollection(), eq(tenant));
    verify(expedienteEstado, never()).etapaOperativa(any(), any());
  }

  @Test
  void filtroDeEtapaCalculaElMapaUnaVezYPaginaSobreLosFiltrados() {
    when(legalCases.findAll(any(Specification.class), any(Sort.class)))
        .thenReturn(List.of(a, b, c));
    when(expedienteEstado.etapasOperativasDeCasos(anyCollection(), eq(tenant)))
        .thenReturn(etapas(a, "notary", "Notaría", b, "e2", "Estudio de título", c, "notary", "Notaría"));

    CaseSummaryPage page =
        servicio().listCasesPage(null, null, null, null, null, null, null, "notaria", false, 0, 20);

    assertThat(page.totalElements()).isEqualTo(2);
    assertThat(page.content()).extracting(fila -> fila.code())
        .containsExactly("LEX-A", "LEX-C");
    assertThat(page.content()).extracting(fila -> fila.stageLabel())
        .containsExactly("Notaría", "Notaría");
    verify(expedienteEstado, times(1)).etapasOperativasDeCasos(anyCollection(), eq(tenant));
    verify(expedienteEstado, never()).etapaOperativa(any(), any());
  }

  @Test
  void listaDeLaBandejaUsaUnaResolucionPorLote() {
    when(legalCases.findByTenantIdAndDeletedAtIsNullOrderByUpdatedAtDesc(tenant))
        .thenReturn(List.of(a, b, c));
    when(authorization.hasPermission(CaseReadScope.READ_ALL)).thenReturn(true);
    when(expedienteEstado.etapasOperativasDeCasos(anyCollection(), eq(tenant)))
        .thenReturn(etapas(a, "e1", "Recepción e ingesta", b, "e2", "Estudio de título", c, "e1", "Recepción e ingesta"));

    var filas = servicio().listCases();

    assertThat(filas).extracting(fila -> fila.responsibleName())
        .containsExactly("Ana Ruiz", "Luis Paz", "Ana Ruiz");
    verify(memberships, times(1)).findAllById(anyIterable());
    verify(users, times(1)).findAllById(anyIterable());
    verify(memberships, never()).findById(any());
  }

  private LegalCase caso(String codigo, UUID membresia) {
    return LegalCase.create(
        tenant, codigo, "EJD", "Escrituración", "Asunto " + codigo, "ALTA", membresia, null,
        Instant.now().plusSeconds(86400));
  }

  private static Map<UUID, EtapaOperativa> etapas(Object... pares) {
    java.util.HashMap<UUID, EtapaOperativa> out = new java.util.HashMap<>();
    for (int i = 0; i < pares.length; i += 3) {
      out.put(((LegalCase) pares[i]).getId(), new EtapaOperativa((String) pares[i + 1], (String) pares[i + 2]));
    }
    return out;
  }

  private CaseService servicio() {
    return new CaseService(
        legalCases,
        authorization,
        tenantParameters,
        slaCalendar,
        memberships,
        users,
        caseParties,
        caseStages,
        stageDefs,
        bootstrap,
        expedienteEstado,
        caseGates,
        estatusRepo,
        etapasRepo,
        productos);
  }
}
