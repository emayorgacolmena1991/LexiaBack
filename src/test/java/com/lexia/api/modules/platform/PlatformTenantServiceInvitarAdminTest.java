package com.lexia.api.modules.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.auth.AuthContext;
import com.lexia.api.modules.auth.AuthException;
import com.lexia.api.modules.auth.AuthPrincipal;
import com.lexia.api.modules.auth.SessionInvalidationService;
import com.lexia.api.modules.auth.UserCredentialRepository;
import com.lexia.api.modules.expedientes.coactivas.actuacion.CoactivaPlantillaCatalogSeeder;
import com.lexia.api.modules.identity.AppUserRepository;
import com.lexia.api.modules.identity.AuditEventRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.identity.LegalEntity;
import com.lexia.api.modules.identity.LegalEntityRepository;
import com.lexia.api.modules.identity.MembershipRepository;
import com.lexia.api.modules.identity.MembershipRoleRepository;
import com.lexia.api.modules.identity.PermissionRepository;
import com.lexia.api.modules.identity.RolePermissionRepository;
import com.lexia.api.modules.identity.RoleRepository;
import com.lexia.api.modules.identity.UserInvitationRepository;
import com.lexia.api.modules.notary.NotaryTenantProfileRepository;
import com.lexia.api.modules.notifications.BrevoProperties;
import com.lexia.api.modules.notifications.EmailNotificationService;
import com.lexia.api.modules.tenancy.Tenant;
import com.lexia.api.modules.tenancy.TenantBinder;
import com.lexia.api.modules.tenancy.TenantModuleRepository;
import com.lexia.api.modules.tenancy.TenantParameterService;
import com.lexia.api.modules.tenancy.TenantRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class PlatformTenantServiceInvitarAdminTest {

  private final UUID operador = UUID.randomUUID();
  private final UUID cliente = UUID.randomUUID();
  private final List<UUID> ligados = new ArrayList<>();

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  /**
   * Con mocks, el alta completa no llega a OK (crear el usuario necesita más repositorios); el orden
   * de restauración se verifica igual, porque el finally corre también ante cualquier excepción.
   */
  @Test
  void inviteAdminDejaLigadoElTenantDelOperadorAlTerminar() {
    PlatformTenantService service = servicio(true);

    try {
      service.inviteAdmin(cliente, solicitud());
    } catch (RuntimeException esperadaPorMocksIncompletos) {
      // Solo interesa el último bind.
    }

    assertEquals(operador, ligados.get(ligados.size() - 1));
  }

  @Test
  void inviteAdminDejaLigadoElTenantDelOperadorSiFallaDespuesDeLigarElCliente() {
    PlatformTenantService service = servicio(false);

    assertThrows(AuthException.class, () -> service.inviteAdmin(cliente, solicitud()));

    assertEquals(cliente, ligados.get(ligados.size() - 2));
    assertEquals(operador, ligados.get(ligados.size() - 1));
  }

  @Test
  void inviteAdminForE2eDejaLigadoElTenantDelOperadorSiFalla() {
    PlatformTenantService service = servicio(false);

    assertThrows(AuthException.class, () -> service.inviteAdminForE2e(cliente, solicitud()));

    assertEquals(operador, ligados.get(ligados.size() - 1));
  }

  private PlatformDtos.InviteAdminRequest solicitud() {
    return new PlatformDtos.InviteAdminRequest("admin@example.com", "Admin Prueba");
  }

  /** Con {@code tieneEntidad} el alta completa la resolución de la persona jurídica; si no, falla después de ligar el cliente. */
  private PlatformTenantService servicio(boolean tieneEntidad) {
    AuthContext.set(new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(), operador, UUID.randomUUID()));
    TenantBinder binder = mock(TenantBinder.class);
    doAnswer(
            inv -> {
              ligados.add(inv.getArgument(0));
              return null;
            })
        .when(binder)
        .bind(any());

    Tenant tenantOperador = mock(Tenant.class);
    when(tenantOperador.getTenantKind()).thenReturn("PLATFORM");
    Tenant tenantCliente = mock(Tenant.class);
    when(tenantCliente.getId()).thenReturn(cliente);
    when(tenantCliente.getStatus()).thenReturn("ACTIVE");
    TenantRepository tenants = mock(TenantRepository.class);
    when(tenants.findById(operador)).thenReturn(Optional.of(tenantOperador));
    when(tenants.findById(cliente)).thenReturn(Optional.of(tenantCliente));

    LegalEntity entidad = mock(LegalEntity.class);
    when(entidad.getId()).thenReturn(UUID.randomUUID());
    LegalEntityRepository legalEntities = mock(LegalEntityRepository.class);
    when(legalEntities.findByTenantId(any())).thenReturn(tieneEntidad ? List.of(entidad) : List.of());

    return new PlatformTenantService(
        tenants,
        mock(TenantModuleRepository.class),
        legalEntities,
        mock(RoleRepository.class),
        mock(PermissionRepository.class),
        mock(RolePermissionRepository.class),
        mock(AppUserRepository.class),
        mock(MembershipRepository.class),
        mock(MembershipRoleRepository.class),
        mock(UserInvitationRepository.class),
        mock(NotaryTenantProfileRepository.class),
        mock(AuthorizationService.class),
        binder,
        mock(TenantParameterService.class),
        mock(EmailNotificationService.class),
        mock(AuditEventRepository.class),
        mock(UserCredentialRepository.class),
        mock(BrevoProperties.class),
        mock(SessionInvalidationService.class),
        mock(JdbcTemplate.class),
        mock(CoactivaPlantillaCatalogSeeder.class),
        mock(PlatformTransactionManager.class));
  }
}
