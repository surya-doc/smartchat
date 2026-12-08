import { Component, inject, input, signal } from '@angular/core';
import { NonNullableFormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatIconModule } from '@angular/material/icon';
import { MatInputModule } from '@angular/material/input';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { safeReturnUrl } from '../../core/auth/return-url';
import { applyServerErrors } from '../../core/http/form-errors';

import { ThemeToggle } from '../../shared/theme-toggle';
import { AuthShowcase } from './auth-showcase';
import { GoogleSignIn } from './google-sign-in';
@Component({
  selector: 'app-register-page',
  imports: [
    ReactiveFormsModule,
    RouterLink,
    MatButtonModule,
    MatFormFieldModule,
    MatIconModule,
    MatInputModule,
    MatProgressSpinnerModule,
    AuthShowcase,
    GoogleSignIn,
    ThemeToggle,
  ],
  templateUrl: './register-page.html',
  styleUrl: './auth-page.scss',
})
export class RegisterPage {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  readonly returnUrl = input<string>();

  // Same rules as RegisterRequest on the backend, so most mistakes are caught before sending.
  protected readonly form = inject(NonNullableFormBuilder).group({
    username: ['', [Validators.required, Validators.minLength(3), Validators.maxLength(50)]],
    email: ['', [Validators.required, Validators.email]],
    password: ['', [Validators.required, Validators.minLength(6)]],
  });
  protected readonly submitting = signal(false);
  protected readonly serverError = signal<string | null>(null);
  protected readonly hidePassword = signal(true);

  protected submit(): void {
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      return;
    }
    this.submitting.set(true);
    this.serverError.set(null);
    const { username, email, password } = this.form.getRawValue();
    this.auth.register({ username: username.trim(), email: email.trim(), password }).subscribe({
      next: () => void this.router.navigateByUrl(safeReturnUrl(this.returnUrl())),
      error: (error: unknown) => {
        this.submitting.set(false);
        if (!this.placeConflict(error)) {
          this.serverError.set(applyServerErrors(this.form, error));
        }
      },
    });
  }

  /** 409 "Email is already registered." / "Username is already taken." goes under that field. */
  private placeConflict(error: unknown): boolean {
    if (!(error instanceof HttpErrorResponse) || error.status !== 409) {
      return false;
    }
    const detail: string = error.error?.detail ?? '';
    const field = /email/i.test(detail) ? 'email' : /username/i.test(detail) ? 'username' : null;
    if (!field) {
      return false;
    }
    this.form.controls[field].setErrors({ server: detail });
    this.form.controls[field].markAsTouched();
    return true;
  }
}
