import { CanActivateFn, Router } from '@angular/router';
import { inject } from '@angular/core';
import { AuthService } from './auth.service';
import { CUSTOMER_ROLE, DRIVER_ROLE, hasRole, portalHomeForRoles } from './auth.models';

export function roleGuard(role: string): CanActivateFn {
  return () => {
    const auth = inject(AuthService);
    const router = inject(Router);
    if (!auth.isAuthenticated()) {
      void router.navigate(['/login']);
      return false;
    }
    const roles = auth.user()?.roles;
    if (hasRole(roles, role)) return true;
    const home = portalHomeForRoles(roles);
    if (home) {
      void router.navigate([home]);
      return false;
    }
    auth.logout();
    void router.navigate(['/login']);
    return false;
  };
}

export const customerRoleGuard = roleGuard(CUSTOMER_ROLE);
export const driverRoleGuard = roleGuard(DRIVER_ROLE);
