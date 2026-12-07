import {
  Component,
  DestroyRef,
  ElementRef,
  afterRenderEffect,
  computed,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { Router } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { problemMessage } from '../../core/http/problem-detail';
import { safeReturnUrl } from '../../core/auth/return-url';

const GIS_SCRIPT = 'https://accounts.google.com/gsi/client';

/** The parts of Google Identity Services (GIS) this component uses. */
interface GoogleAccountsId {
  initialize(config: {
    client_id: string;
    callback: (response: { credential: string }) => void;
    ux_mode?: 'popup' | 'redirect';
    context?: 'signin' | 'signup' | 'use';
  }): void;
  renderButton(parent: HTMLElement, options: Record<string, unknown>): void;
  cancel(): void;
}

declare global {
  interface Window {
    google?: { accounts: { id: GoogleAccountsId } };
  }
}

let scriptLoading: Promise<void> | null = null;

/** Loads Google's script once per page, however many buttons are shown. */
function loadGoogleScript(): Promise<void> {
  if (window.google?.accounts?.id) {
    return Promise.resolve();
  }
  scriptLoading ??= new Promise<void>((resolve, reject) => {
    const script = document.createElement('script');
    script.src = GIS_SCRIPT;
    script.async = true;
    script.onload = () => resolve();
    script.onerror = () => {
      scriptLoading = null;
      reject(new Error('Could not load Google sign-in'));
    };
    document.head.appendChild(script);
  });
  return scriptLoading;
}

/**
 * "Continue with Google". Google's button returns an ID token (a JWT signed by Google); the backend
 * verifies it and answers with our own session token, exactly like a password login. Shows nothing
 * when the server has no Google client id configured.
 */
@Component({
  selector: 'app-google-sign-in',
  template: `
    @if (enabled()) {
      <div class="divider" role="separator"><span>or</span></div>
      <div #button class="google-button"></div>
    }
  `,
  styles: `
    :host {
      display: block;
    }
    .divider {
      display: flex;
      align-items: center;
      gap: 12px;
      margin: 16px 0;
      font: var(--mat-sys-label-medium);
      color: var(--mat-sys-on-surface-variant);
    }
    .divider::before,
    .divider::after {
      content: '';
      flex: 1;
      border-top: 1px solid var(--mat-sys-outline-variant);
    }
    .google-button {
      display: flex;
      justify-content: center;
      min-height: 44px;
    }
  `,
})
export class GoogleSignIn {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  /** Where to go after signing in (the login page's returnUrl). */
  readonly returnUrl = input<string>();
  readonly context = input<'signin' | 'signup'>('signin');
  /** A message to show the user, or null to clear it. */
  readonly error = output<string | null>();

  private readonly clientId = signal<string | null>(null);
  protected readonly enabled = computed(() => this.clientId() !== null);
  private readonly container = viewChild<ElementRef<HTMLElement>>('button');
  private started = false;
  private destroyed = false;

  constructor() {
    inject(DestroyRef).onDestroy(() => {
      this.destroyed = true;
      window.google?.accounts.id.cancel();
    });
    this.auth.providers().subscribe({
      next: ({ googleClientId }) => this.clientId.set(googleClientId || null),
      error: () => undefined, // no Google button; password sign-in still works
    });
    // Google draws its button into our element, so wait until that element is on screen.
    afterRenderEffect(() => {
      const element = this.container()?.nativeElement;
      const clientId = this.clientId();
      if (element && clientId && !this.started) {
        this.started = true;
        void this.render(element, clientId);
      }
    });
  }

  private async render(element: HTMLElement, clientId: string): Promise<void> {
    try {
      await loadGoogleScript();
    } catch {
      this.error.emit("Google sign-in couldn't load. Check your connection or use your password.");
      return;
    }
    const google = window.google?.accounts.id;
    if (this.destroyed || !google) {
      return;
    }
    google.initialize({
      client_id: clientId,
      callback: ({ credential }) => this.signIn(credential),
      ux_mode: 'popup',
      context: this.context(),
    });
    google.renderButton(element, {
      type: 'standard',
      theme: 'outline',
      size: 'large',
      shape: 'pill',
      text: this.context() === 'signup' ? 'signup_with' : 'continue_with',
      width: Math.min(element.clientWidth || 320, 400),
    });
  }

  private signIn(credential: string): void {
    this.error.emit(null);
    this.auth.loginWithGoogle(credential).subscribe({
      next: () => void this.router.navigateByUrl(safeReturnUrl(this.returnUrl())),
      error: (error: unknown) => this.error.emit(problemMessage(error)),
    });
  }
}
