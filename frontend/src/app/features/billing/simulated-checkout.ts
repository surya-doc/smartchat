import { DatePipe, LowerCasePipe } from '@angular/common';
import { Component, effect, inject, input, signal } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { Router, RouterLink } from '@angular/router';
import { BillingApi } from '../../core/api/billing-api';
import { Payment } from '../../core/api/models';
import { problemMessage } from '../../core/http/problem-detail';
import { formatMoney } from '../../core/ui/files';

/**
 * Stands in for Stripe's hosted checkout page when the server has no Stripe key. Nothing is typed
 * in and no money moves: "Pay" makes the server send itself a signed, Stripe-format webhook, which
 * completes the payment the same way a real one would.
 */
@Component({
  selector: 'app-simulated-checkout',
  host: { class: 'page' },
  imports: [
    DatePipe,
    LowerCasePipe,
    RouterLink,
    MatButtonModule,
    MatIconModule,
    MatProgressSpinnerModule,
  ],
  template: `
    <div class="checkout-page">
      @if (payment(); as payment) {
        <section class="checkout-card">
          <p class="test-tag"><mat-icon>science</mat-icon> Test checkout</p>
          <h1>{{ payment.planName }}</h1>
          <p class="amount">{{ formatMoney(payment.amountMinor, payment.currency) }}</p>
          <p class="muted">
            This is SmartChat's simulated payment page. No card details are needed and no money is
            charged. Paying here makes the server receive a signed payment webhook, just like with
            Stripe.
          </p>
          @if (payment.status === 'PENDING') {
            <div class="actions">
              <button matButton (click)="finish('CANCEL')" [disabled]="busy()">Cancel</button>
              <button matButton="filled" (click)="finish('PAY')" [disabled]="busy()">
                @if (busy()) {
                  <mat-spinner diameter="18" aria-label="Paying" />
                } @else {
                  <mat-icon>lock</mat-icon>
                }
                Pay {{ formatMoney(payment.amountMinor, payment.currency) }}
              </button>
            </div>
          } @else {
            <p class="banner banner-info">
              This checkout is already finished ({{ payment.status | lowercase }}).
            </p>
            <a matButton="filled" routerLink="/billing">Back to Premium &amp; payments</a>
          }
          <p class="reference muted">
            Reference {{ payment.reference }} · started
            {{ payment.createdAt | date: 'd MMM, h:mm a' }}
          </p>
        </section>
      } @else if (error(); as message) {
        <section class="checkout-card">
          <p class="banner banner-error" role="alert"><mat-icon>error</mat-icon> {{ message }}</p>
          <a matButton="filled" routerLink="/billing">Back to Premium &amp; payments</a>
        </section>
      } @else {
        <div class="center"><mat-spinner diameter="40" aria-label="Loading checkout" /></div>
      }
    </div>
  `,
  styles: `
    .checkout-page {
      flex: 1;
      display: grid;
      place-items: center;
      padding: 24px;
      overflow-y: auto;
      background: var(--mat-sys-surface-container-low);
    }
    .checkout-card {
      width: min(420px, 100%);
      padding: 28px;
      border-radius: 20px;
      background: var(--mat-sys-surface);
      border: 1px solid var(--mat-sys-outline-variant);
      box-shadow: var(--mat-sys-level2);
    }
    .test-tag {
      display: inline-flex;
      align-items: center;
      gap: 4px;
      margin: 0 0 12px;
      padding: 2px 10px;
      border-radius: 999px;
      font: var(--mat-sys-label-medium);
      background: var(--mat-sys-tertiary-container);
      color: var(--mat-sys-on-tertiary-container);
      mat-icon {
        width: 16px;
        height: 16px;
        font-size: 16px;
      }
    }
    h1 {
      margin: 0;
      font: var(--mat-sys-title-large);
    }
    .amount {
      margin: 8px 0 16px;
      font: var(--mat-sys-display-small);
    }
    .actions {
      display: flex;
      justify-content: flex-end;
      gap: 8px;
      margin-top: 24px;
    }
    .reference {
      margin: 20px 0 0;
      overflow-wrap: anywhere;
    }
  `,
})
export class SimulatedCheckout {
  private readonly api = inject(BillingApi);
  private readonly router = inject(Router);

  /** The :sessionId route param. */
  readonly sessionId = input.required<string>();

  protected readonly payment = signal<Payment | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly formatMoney = formatMoney;

  constructor() {
    effect(() => {
      this.api.checkoutSession(this.sessionId()).subscribe({
        next: (payment) => this.payment.set(payment),
        error: (error: unknown) => this.error.set(problemMessage(error)),
      });
    });
  }

  protected finish(outcome: 'PAY' | 'CANCEL'): void {
    const payment = this.payment();
    if (!payment || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.api.simulate(this.sessionId(), outcome).subscribe({
      // Same return URLs Stripe would use, so the Premium page handles both the same way.
      next: () =>
        void this.router.navigate(['/billing'], {
          queryParams: { payment: payment.id, result: outcome === 'PAY' ? 'success' : 'cancelled' },
          replaceUrl: true,
        }),
      error: () => this.busy.set(false),
    });
  }
}
