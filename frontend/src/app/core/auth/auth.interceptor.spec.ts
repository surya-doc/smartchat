import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { environment } from '../../../environments/environment';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';

describe('authInterceptor', () => {
  const api = `${environment.apiUrl}/api/rooms`;

  function setup(token: string | null) {
    const auth = { token: () => token, logout: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthService, useValue: auth },
      ],
    });
    return {
      auth,
      client: TestBed.inject(HttpClient),
      http: TestBed.inject(HttpTestingController),
    };
  }

  it('adds the bearer token to API calls', () => {
    const { client, http } = setup('abc.def.ghi');
    client.get(api).subscribe();
    expect(http.expectOne(api).request.headers.get('Authorization')).toBe('Bearer abc.def.ghi');
  });

  it('never sends the token to another host', () => {
    const { client, http } = setup('abc.def.ghi');
    client.get('https://example.com/data').subscribe();
    expect(http.expectOne('https://example.com/data').request.headers.has('Authorization')).toBe(
      false,
    );
  });

  it('logs out when the API rejects the token', () => {
    const { auth, client, http } = setup('abc.def.ghi');
    client.get(api).subscribe({ error: () => undefined });
    http.expectOne(api).flush(null, { status: 401, statusText: 'Unauthorized' });
    expect(auth.logout).toHaveBeenCalledWith('expired');
  });

  it('does not log out on a 401 when no token was sent (wrong password)', () => {
    const { auth, client, http } = setup(null);
    const login = `${environment.apiUrl}/api/auth/login`;
    client.post(login, {}).subscribe({ error: () => undefined });
    http.expectOne(login).flush(null, { status: 401, statusText: 'Unauthorized' });
    expect(auth.logout).not.toHaveBeenCalled();
  });
});
