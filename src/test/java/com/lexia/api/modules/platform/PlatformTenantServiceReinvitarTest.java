package com.lexia.api.modules.platform;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.auth.AuthContext;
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
import com.lexia.api.modules.identity.Membership;
import com.lexia.api.modules.identity.MembershipRepository;
import com.lexia.api.modules.identity.MembershipRole;
import com.lexia.api.modules.identity.MembershipRoleRepository;
import com.lexia.api.modules.identity.PermissionRepository;
import com.lexia.api.modules.identity.Role;
import com.lexia.api.modules.identity.RolePermissionRepository;
import com.lexia.api.modules.identity.RoleRepository;
import com.lexia.api.modules.identity.UserInvitation;
import com.lexia.api.modules.identity.UserInvitationRepository;
import com.lexia.api.modules.notary.NotaryTenantProfileRepository;
import com.lexia.api.modules.notifications.BrevoProperties;
import com.lexia.api.modules.notifications.EmailNotificationService;
import com.lexia.api.modules.tenancy.Tenant;
import com.lexia.api.modules.tenancy.TenantBinder;
import com.lexia.api.modules.tenancy.TenantModuleRepository;
import com.lexia.api.modules.tenancy.TenantParameterService;
import com.lexia.api.modules.tenancy.TenantRepository;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.mockito.AdditionalAnswers;

/**
 * Re-invitar a un correo con invitación abierta: la anterior se revoca y se persiste (flush) antes
 * de insertar la nueva, para no violar ux_user_invitation_pending. Mockito verifica el orden de las
 * llamadas; la restricción de BD en sí no se ejecuta aquí.
 */
class PlatformTenantServiceReinvitarTest {

  private static final String EMAIL = "ana.torres@example.com";

  @AfterEach
  void limpiar() {
    AuthContext.clear();
  }

  @Test
  void reinvitarRevocaLaPendienteYHaceFlushAntesDeInsertarLaNueva() throws Exception {
    UUID tenantId = UUID.randomUUID();
    AuthContext.set(
        new AuthPrincipal(UUID.randomUUID(), UUID.randomUUID(), tenantId, UUID.randomUUID()));

    Tenant tenant = mock(Tenant.class);
    when(tenant.getId()).thenReturn(tenantId);
    when(tenant.getStatus()).thenReturn("ACTIVE");
    when(tenant.getTenantKind()).thenReturn("LEGAL_FIRM");
    when(tenant.getName()).thenReturn("Bufete Prueba");
    TenantRepository tenants = mock(TenantRepository.class);
    when(tenants.findById(tenantId)).thenReturn(Optional.of(tenant));

    LegalEntity entidad = mock(LegalEntity.class);
    when(entidad.getId()).thenReturn(UUID.randomUUID());
    LegalEntityRepository legalEntities = mock(LegalEntityRepository.class);
    when(legalEntities.findByTenantId(tenantId)).thenReturn(List.of(entidad));

    AppUser usuario = mock(AppUser.class);
    when(usuario.getId()).thenReturn(UUID.randomUUID());
    AppUserRepository users = mock(AppUserRepository.class);
    when(users.findByEmail(EMAIL)).thenReturn(Optional.of(usuario));

    Role rolAdmin = mock(Role.class);
    when(rolAdmin.getId()).thenReturn(UUID.randomUUID());
    RoleRepository roles = mock(RoleRepository.class);
    when(roles.findByTenantIdAndCode(tenantId, "ADMIN")).thenReturn(Optional.of(rolAdmin));

    MembershipRepository memberships = mock(MembershipRepository.class);
    when(memberships.save(any(Membership.class))).thenAnswer(AdditionalAnswers.returnsFirstArg());
    MembershipRoleRepository membershipRoles = mock(MembershipRoleRepository.class);
    when(membershipRoles.save(any(MembershipRole.class)))
        .thenAnswer(AdditionalAnswers.returnsFirstArg());

    UserInvitation pendiente = mock(UserInvitation.class);
    UserInvitationRepository invitations = mock(UserInvitationRepository.class);
    when(invitations.findByTenantIdAndEmailIgnoreCaseAndAcceptedAtIsNullAndRevokedAtIsNull(
            tenantId, EMAIL))
        .thenReturn(List.of(pendiente));
    when(invitations.save(any(UserInvitation.class)))
        .thenAnswer(AdditionalAnswers.returnsFirstArg());

    TenantParameterService parametros = mock(TenantParameterService.class);
    when(parametros.getInviteTtlHours(tenantId)).thenReturn(72);
    EmailNotificationService emails = mock(EmailNotificationService.class);

    PlatformTransactionManager tx = mock(PlatformTransactionManager.class);
    TenantBinder binder = mock(TenantBinder.class);
    doAnswer(inv -> null).when(binder).bind(any());

    PlatformTenantService service =
        new PlatformTenantService(
            tenants,
            mock(TenantModuleRepository.class),
            legalEntities,
            roles,
            mock(PermissionRepository.class),
            mock(RolePermissionRepository.class),
            users,
            memberships,
            membershipRoles,
            invitations,
            mock(NotaryTenantProfileRepository.class),
            mock(AuthorizationService.class),
            binder,
            parametros,
            emails,
            mock(AuditEventRepository.class),
            mock(UserCredentialRepository.class),
            mock(BrevoProperties.class),
            mock(SessionInvalidationService.class),
            mock(JdbcTemplate.class),
            mock(CoactivaPlantillaCatalogSeeder.class),
            tx);

    Method reinvitar =
        PlatformTenantService.class.getDeclaredMethod(
            "issueAdditionalAdmin", UUID.class, String.class, String.class);
    reinvitar.setAccessible(true);
    assertDoesNotThrow(() -> reinvitar.invoke(service, tenantId, EMAIL, "Ana Torres"));

    verify(pendiente).revoke();
    InOrder orden = inOrder(pendiente, invitations);
    orden.verify(pendiente).revoke();
    orden.verify(invitations).flush();
    orden
        .verify(invitations)
        .save(argThat((UserInvitation nueva) -> nueva != pendiente));
    verify(invitations, times(1)).flush();
    verify(invitations, times(1)).save(argThat((UserInvitation nueva) -> nueva != pendiente));
    verify(emails).sendUserInvitation(any(), any(), any(), any(), any());
  }
}
