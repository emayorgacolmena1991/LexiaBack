package com.lexia.api.modules.platform;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.lexia.api.modules.auth.AuthException;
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
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

class PlatformTenantServiceAltaAdminTest {

  @Test
  void laPersonaJuridicaSeBuscaConElTenantDeLaRutaYaLigado() throws Exception {
    UUID tenantId = UUID.randomUUID();
    AtomicReference<UUID> ligado = new AtomicReference<>();

    TenantBinder binder = mock(TenantBinder.class);
    doAnswer(inv -> {
          ligado.set(inv.getArgument(0));
          return null;
        })
        .when(binder)
        .bind(any());

    Tenant tenant = mock(Tenant.class);
    when(tenant.getId()).thenReturn(tenantId);
    when(tenant.getStatus()).thenReturn("ACTIVE");
    TenantRepository tenants = mock(TenantRepository.class);
    when(tenants.findById(tenantId)).thenReturn(Optional.of(tenant));

    // RLS simulado: la fila solo es visible si el tenant ligado es el de la ruta.
    LegalEntity entidad = mock(LegalEntity.class);
    when(entidad.getId()).thenReturn(UUID.randomUUID());
    LegalEntityRepository legalEntities = mock(LegalEntityRepository.class);
    when(legalEntities.findByTenantId(any()))
        .thenAnswer(
            inv -> {
              UUID consultado = inv.getArgument(0);
              return consultado.equals(tenantId) && consultado.equals(ligado.get())
                  ? List.of(entidad)
                  : List.<LegalEntity>of();
            });

    PlatformTenantService service =
        new PlatformTenantService(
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

    Method alta =
        PlatformTenantService.class.getDeclaredMethod(
            "issueAdditionalAdmin", UUID.class, String.class, String.class);
    alta.setAccessible(true);
    try {
      alta.invoke(service, tenantId, "ana.torres@example.com", "Ana Torres");
    } catch (InvocationTargetException e) {
      // Lo posterior a resolver la persona jurídica usa mocks vacíos; aquí solo importa que no sea RLS.
      if (e.getCause() instanceof AuthException ae && "LEGAL_ENTITY_MISSING".equals(ae.getCode())) {
        throw new AssertionError("la persona jurídica se buscó sin el tenant ligado (RLS)", ae);
      }
    }

    InOrder orden = inOrder(binder, legalEntities);
    orden.verify(binder).bind(tenantId);
    orden.verify(legalEntities).findByTenantId(tenantId);
  }
}
