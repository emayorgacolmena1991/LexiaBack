package com.lexia.api.modules.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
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
import com.lexia.api.modules.identity.AppUser;
import com.lexia.api.modules.identity.AppUserRepository;
import com.lexia.api.modules.identity.AuditEventRepository;
import com.lexia.api.modules.identity.AuthorizationService;
import com.lexia.api.modules.identity.LegalEntity;
import com.lexia.api.modules.identity.LegalEntityRepository;
import com.lexia.api.modules.identity.MembershipRepository;
import com.lexia.api.modules.identity.MembershipRoleRepository;
import com.lexia.api.modules.identity.PermissionRepository;
import com.lexia.api.modules.identity.RolePermissionRepository;
import com.lexia.api.modules.identity.Role;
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

  @Test
  void inviteAdminDejaLigadoElTenantDelOperadorAlTerminar() {
    PlatformTenantService service = servicio(true);

    PlatformDtos.InviteAdminResponse respuesta = service.inviteAdmin(cliente, solicitud());

    assertFalse(respuesta.adminActivated());
    assertNotNull(respuesta.invitationId());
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

    // Flujo de invitación para un usuario nuevo (sin credencial): todo lo demás responde con eco o vacío.
    AppUser usuario = mock(AppUser.class);
    when(usuario.getId()).thenReturn(UUID.randomUUID());
    AppUserRepository users = mock(AppUserRepository.class);
    when(users.findByEmail(any())).thenReturn(Optional.of(usuario));
    Role rolAdmin = mock(Role.class);
    when(rolAdmin.getId()).thenReturn(UUID.randomUUID());
    RoleRepository roles = mock(RoleRepository.class);
    when(roles.findByTenantIdAndCode(any(), any())).thenReturn(Optional.of(rolAdmin));
    MembershipRepository memberships = mock(MembershipRepository.class);
    when(memberships.save(any())).thenAnswer(returnsFirstArg());
    UserInvitationRepository invitations = mock(UserInvitationRepository.class);
    when(invitations.save(any())).thenAnswer(returnsFirstArg());

    return new PlatformTenantService(
        tenants,
        mock(TenantModuleRepository.class),
        legalEntities,
        roles,
        mock(PermissionRepository.class),
        mock(RolePermissionRepository.class),
        users,
        memberships,
        mock(MembershipRoleRepository.class),
        invitations,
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
