import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService, AuthStage, routeFor } from './auth';

/** Lets a route through only at the given login stage; otherwise sends the user where they belong. */
export function stageGuard(...allowed: (AuthStage | 'SETUP')[]): CanActivateFn {
  return async () => {
    const auth = inject(AuthService);
    const router = inject(Router);
    let state;
    try {
      state = await auth.ensureLoaded();
    } catch {
      // Offline or server down: let the app shell show its own "no connection" state.
      return allowed.includes('AUTHENTICATED');
    }
    const here = state.stage === 'ANONYMOUS' && state.noAccountsYet ? 'SETUP' : state.stage;
    return allowed.includes(here) ? true : router.parseUrl(routeFor(state));
  };
}
