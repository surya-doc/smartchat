import { TestBed } from '@angular/core/testing';
import {
  ActivatedRouteSnapshot,
  Router,
  RouterStateSnapshot,
  UrlTree,
  provideRouter,
} from '@angular/router';
import { authGuard, guestGuard } from './auth.guards';
import { AuthService } from './auth.service';

describe('auth guards', () => {
  function setup(loggedIn: boolean) {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: { isLoggedIn: () => loggedIn } },
      ],
    });
    return TestBed.inject(Router);
  }

  const route = {} as ActivatedRouteSnapshot;
  const state = (url: string) => ({ url }) as RouterStateSnapshot;

  it('sends a logged-out user to login and remembers the page', () => {
    const router = setup(false);
    const result = TestBed.runInInjectionContext(() => authGuard(route, state('/invite/xyz')));
    expect(router.serializeUrl(result as UrlTree)).toBe('/login?returnUrl=%2Finvite%2Fxyz');
  });

  it('lets a logged-in user through', () => {
    setup(true);
    expect(TestBed.runInInjectionContext(() => authGuard(route, state('/rooms')))).toBe(true);
  });

  it('keeps a logged-in user away from the login page', () => {
    const router = setup(true);
    const result = TestBed.runInInjectionContext(() => guestGuard(route, state('/login')));
    expect(router.serializeUrl(result as UrlTree)).toBe('/rooms');
  });
});
