import { DatePipe } from '@angular/common';
import { Component, DestroyRef, computed, inject, input, signal } from '@angular/core';
import { takeUntilDestroyed, toObservable } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MatIconModule } from '@angular/material/icon';
import { MatProgressSpinnerModule } from '@angular/material/progress-spinner';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Router } from '@angular/router';
import { EMPTY, filter, switchMap, takeWhile, timer } from 'rxjs';
import { BillingApi } from '../../core/api/billing-api';
import { BillingOverview, Payment, Plan, RazorpayCheckoutOptions } from '../../core/api/models';
import { RazorpayCheckout } from '../../core/payments/razorpay-checkout';
import { formatMoney } from '../../core/ui/files';
import { Notifier } from '../../core/ui/notifier';
import { ProfileStore } from '../profile/profile-store';

const POLL_EVERY_MS = 1500;
const POLL_TIMES = 20; // ~30 s: webhooks usually arrive within a few seconds

/** What happened when the user came back from checkout (?payment=..&result=..). */
type ReturnState =
  | { status: 'none' }
  | { status: 'confirming' }
  | { status: 'paid'; payment: Payment }
  | { status: 'failed'; payment: Payment }
  | { status: 'cancelled' }
  | { status: 'slow' };

/**
 * /billing: Premium status, the plan, and the transaction history.
 *
 * Returning from checkout with result=success doesn't make anyone Premium: only the payment
 * provider's webhook does. So the page polls the payment until the webhook has completed it.
 * With Razorpay the checkout opens right here instead, and the server verifies its result.
 */
@Component({
  selector: 'app-billing-page',
  host: { class: 'page' },
  imports: [DatePipe, MatButtonModule, MatIconModule, MatProgressSpinnerModule, MatTooltipModule],
  templateUrl: './billing-page.html',
  styleUrl: './billing-page.scss',
})
export class BillingPage {
  private readonly api = inject(BillingApi);
  private readonly router = inject(Router);
  private readonly profile = inject(ProfileStore);
  private readonly razorpay = inject(RazorpayCheckout);
  private readonly notifier = inject(Notifier);
  private readonly destroyRef = inject(DestroyRef);

  /** Query params set by the checkout's return URL. */
  readonly payment = input<string>();
  readonly result = input<string>();

  protected readonly overview = signal<BillingOverview | null>(null);
  protected readonly history = signal<Payment[] | null>(null);
  protected readonly returnState = signal<ReturnState>({ status: 'none' });
  protected readonly startingCheckout = signal<string | null>(null);
  protected readonly formatMoney = formatMoney;
  /** The completed payment, after returning from a successful checkout. */
  protected readonly paidPayment = computed(() => {
    const state = this.returnState();
    return state.status === 'paid' ? state.payment : null;
  });

  constructor() {
    this.load();

    toObservable(computed(() => ({ payment: this.payment(), result: this.result() })))
      .pipe(
        filter(({ payment, result }) => !!payment && !!result),
        switchMap(({ payment, result }) => {
          if (result !== 'success') {
            this.returnState.set({ status: 'cancelled' });
            return EMPTY;
          }
          this.returnState.set({ status: 'confirming' });
          return this.pollPayment(Number(payment));
        }),
        takeUntilDestroyed(),
      )
      .subscribe();
  }

  protected checkout(plan: Plan): void {
    this.startingCheckout.set(plan.code);
    this.api.checkout(plan.code).subscribe({
      next: ({ paymentId, checkoutUrl, razorpay }) => {
        if (razorpay) {
          this.payWithRazorpay(paymentId, razorpay);
          return;
        }
        if (!checkoutUrl) {
          this.startingCheckout.set(null);
          return;
        }
        // The simulated checkout is a page of this app; Stripe's is on stripe.com.
        if (checkoutUrl.startsWith(window.location.origin)) {
          void this.router.navigateByUrl(checkoutUrl.slice(window.location.origin.length));
        } else {
          window.location.assign(checkoutUrl);
        }
      },
      error: () => this.startingCheckout.set(null),
    });
  }

  /**
   * Razorpay's checkout opens over this page. Its success result is only a claim until the server
   * has checked the signature and asked Razorpay; if that check can't finish yet, the page waits
   * for the payment the same way it does after a redirect.
   */
  private payWithRazorpay(paymentId: number, checkout: RazorpayCheckoutOptions): void {
    this.razorpay
      .open(checkout)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: (result) => {
          this.startingCheckout.set(null);
          if (result.outcome === 'closed') {
            this.returnState.set({ status: 'cancelled' });
            return;
          }
          this.returnState.set({ status: 'confirming' });
          this.api
            .verifyRazorpay({
              paymentId,
              razorpayPaymentId: result.response.razorpay_payment_id,
              razorpaySignature: result.response.razorpay_signature,
            })
            .subscribe({
              next: (payment) => this.showResult(payment),
              error: () => this.pollPayment(paymentId).subscribe(),
            });
        },
        error: (error: unknown) => {
          this.startingCheckout.set(null);
          this.notifier.error(
            error instanceof Error ? error.message : "The checkout couldn't be opened.",
          );
        },
      });
  }

  protected dismissReturn(): void {
    this.returnState.set({ status: 'none' });
    void this.router.navigate([], { queryParams: {}, replaceUrl: true });
  }

  protected statusLabel(payment: Payment): string {
    switch (payment.status) {
      case 'COMPLETED':
        return 'Paid';
      case 'PENDING':
        return 'Pending';
      case 'EXPIRED':
        return 'Cancelled';
      case 'FAILED':
        return 'Failed';
    }
  }

  private load(): void {
    this.api.overview().subscribe((overview) => this.overview.set(overview));
    this.api.history().subscribe((history) => this.history.set(history));
  }

  private pollPayment(paymentId: number) {
    let attempts = 0;
    return timer(0, POLL_EVERY_MS).pipe(
      switchMap(() => this.api.payment(paymentId)),
      takeWhile((payment) => {
        attempts++;
        if (payment.status === 'PENDING') {
          if (attempts >= POLL_TIMES) {
            this.returnState.set({ status: 'slow' });
            return false;
          }
          return true;
        }
        this.showResult(payment);
        return false;
      }),
      takeUntilDestroyed(this.destroyRef),
    );
  }

  private showResult(payment: Payment): void {
    if (payment.status === 'PENDING') {
      this.pollPayment(payment.id).subscribe();
      return;
    }
    this.returnState.set(
      payment.status === 'COMPLETED' ? { status: 'paid', payment } : { status: 'failed', payment },
    );
    this.load();
    this.profile.load(); // the plan and the upload limit changed
  }
}
