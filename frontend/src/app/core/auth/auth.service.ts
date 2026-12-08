import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { Observable, map } from 'rxjs';
import { apiUrl } from '../api/api-url';
import { AuthProviders, AuthResponse, LoginRequest, RegisterRequest } from '../api/models';
import { skipErrorToast } from '../http/http-context';
import { jwtExpiryMs } from './jwt';

export interface Session {
  token: string;
  username: string;
  email: string;
  tier: string;
  /** Epoch millis taken from the token's "exp" claim. */
  expiresAt: number;
}

export const SESSION_STORAGE_KEY = 'smartchat.session';

/**
 * Holds the logged-in user as a signal. The session survives page reloads through
 * localStorage, and the user is logged out automatically when the token expires.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly router = inject(Router);
  private readonly baseUrl = apiUrl('/api/auth');
  private expiryTimer?: ReturnType<typeof setTimeout>;

  private readonly _session = signal<Session | null>(null);
  readonly session = this._session.asReadonly();
  readonly isLoggedIn = computed(() => this._session() !== null);

  constructor() {
    const stored = readStoredSession();
    if (stored) {
      this.setSession(stored);
    }
  }

  login(request: LoginRequest): Observable<void> {
    return this.http
      .post<AuthResponse>(`${this.baseUrl}/login`, request, { context: skipErrorToast() })
      .pipe(map((response) => this.startSession(response)));
  }

  register(request: RegisterRequest): Observable<void> {
    return this.http
      .post<AuthResponse>(`${this.baseUrl}/register`, request, { context: skipErrorToast() })
      .pipe(map((response) => this.startSession(response)));
  }

  /** Signs in with the ID token ("credential") from Google's button; the server returns our own JWT. */
  loginWithGoogle(credential: string): Observable<void> {
    return this.http
      .post<AuthResponse>(`${this.baseUrl}/google`, { credential }, { context: skipErrorToast() })
      .pipe(map((response) => this.startSession(response)));
  }

  /** Which sign-in options the server has turned on. */
  providers(): Observable<AuthProviders> {
    return this.http.get<AuthProviders>(`${this.baseUrl}/providers`, { context: skipErrorToast() });
  }

  /** The token to send, or null when logged out or expired. */
  token(): string | null {
    const session = this._session();
    return session && session.expiresAt > Date.now() ? session.token : null;
  }

  logout(reason?: 'expired'): void {
    clearTimeout(this.expiryTimer);
    localStorage.removeItem(SESSION_STORAGE_KEY);
    this._session.set(null);
    void this.router.navigate(['/login'], { queryParams: reason ? { reason } : {} });
  }

  private startSession(response: AuthResponse): void {
    const session: Session = { ...response, expiresAt: jwtExpiryMs(response.token) };
    localStorage.setItem(SESSION_STORAGE_KEY, JSON.stringify(session));
    this.setSession(session);
  }

  private setSession(session: Session): void {
    this._session.set(session);
    clearTimeout(this.expiryTimer);
    // setTimeout overflows above ~24.8 days; tokens here live far shorter than that.
    const delay = Math.min(session.expiresAt - Date.now(), 2_147_483_647);
    this.expiryTimer = setTimeout(() => this.logout('expired'), delay);
  }
}

function readStoredSession(): Session | null {
  try {
    const raw = localStorage.getItem(SESSION_STORAGE_KEY);
    const session = raw ? (JSON.parse(raw) as Session) : null;
    if (session?.token && session.expiresAt > Date.now()) {
      return session;
    }
  } catch {
    // Corrupt or unavailable storage: start logged out.
  }
  localStorage.removeItem(SESSION_STORAGE_KEY);
  return null;
}
