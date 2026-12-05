import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { fakeJwt } from '../../../testing/jwt';
import { environment } from '../../../environments/environment';
import { AuthService, SESSION_STORAGE_KEY } from './auth.service';

describe('AuthService', () => {
  const HOUR = 60 * 60 * 1000;

  function setup() {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    const router = TestBed.inject(Router);
    const navigate = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    return {
      auth: TestBed.inject(AuthService),
      http: TestBed.inject(HttpTestingController),
      navigate,
    };
  }

  beforeEach(() => localStorage.clear());

  it('stores the session after a successful login', () => {
    const { auth, http } = setup();
    const token = fakeJwt(Date.now() + HOUR);

    auth.login({ email: 'alice@example.com', password: 'secret1' }).subscribe();
    http
      .expectOne(`${environment.apiUrl}/api/auth/login`)
      .flush({ token, username: 'alice', email: 'alice@example.com', tier: 'FREE' });

    expect(auth.isLoggedIn()).toBe(true);
    expect(auth.token()).toBe(token);
    expect(JSON.parse(localStorage.getItem(SESSION_STORAGE_KEY)!).username).toBe('alice');
  });

  it('restores a saved session after a page reload', () => {
    const token = fakeJwt(Date.now() + HOUR);
    localStorage.setItem(
      SESSION_STORAGE_KEY,
      JSON.stringify({
        token,
        username: 'alice',
        email: 'a@x.io',
        tier: 'FREE',
        expiresAt: Date.now() + HOUR,
      }),
    );

    expect(setup().auth.session()?.username).toBe('alice');
  });

  it('ignores and removes a saved session whose token has expired', () => {
    const token = fakeJwt(Date.now() - 1000);
    localStorage.setItem(
      SESSION_STORAGE_KEY,
      JSON.stringify({
        token,
        username: 'alice',
        email: 'a@x.io',
        tier: 'FREE',
        expiresAt: Date.now() - 1000,
      }),
    );

    expect(setup().auth.isLoggedIn()).toBe(false);
    expect(localStorage.getItem(SESSION_STORAGE_KEY)).toBeNull();
  });

  it('clears everything and goes to the login page on logout', () => {
    const { auth, http, navigate } = setup();
    auth.login({ email: 'alice@example.com', password: 'secret1' }).subscribe();
    http.expectOne(`${environment.apiUrl}/api/auth/login`).flush({
      token: fakeJwt(Date.now() + HOUR),
      username: 'alice',
      email: 'alice@example.com',
      tier: 'FREE',
    });

    auth.logout('expired');

    expect(auth.isLoggedIn()).toBe(false);
    expect(auth.token()).toBeNull();
    expect(localStorage.getItem(SESSION_STORAGE_KEY)).toBeNull();
    expect(navigate).toHaveBeenCalledWith(['/login'], { queryParams: { reason: 'expired' } });
  });
});
