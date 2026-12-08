import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { BillingOverview, Payment, RazorpayCheckoutOptions } from '../../core/api/models';
import { RazorpayCheckout, RazorpayResult } from '../../core/payments/razorpay-checkout';
import { Notifier } from '../../core/ui/notifier';
import { ProfileStore } from '../profile/profile-store';
import { BillingPage } from './billing-page';

describe('BillingPage with Razorpay', () => {
  const overview: BillingOverview = {
    provider: 'RAZORPAY',
    testMode: true,
    premium: false,
    premiumUntil: null,
    plans: [
      {
        code: 'PREMIUM_MONTH',
        name: 'Premium (30 days)',
        amountMinor: 19900,
        currency: 'INR',
        durationDays: 30,
        perks: ['Bigger files'],
      },
    ],
  };
  const options: RazorpayCheckoutOptions = {
    keyId: 'rzp_test_key',
    orderId: 'order_1',
    amount: 19900,
    currency: 'INR',
    name: 'SmartChat',
    description: 'Premium (30 days)',
    prefillName: 'alice',
    prefillEmail: 'alice@example.com',
  };
  const paid: Payment = {
    id: 9,
    plan: 'PREMIUM_MONTH',
    planName: 'Premium (30 days)',
    amountMinor: 19900,
    currency: 'INR',
    status: 'COMPLETED',
    provider: 'RAZORPAY',
    reference: 'order_1',
    createdAt: '2026-12-08T10:00:00',
    paidAt: '2026-12-08T10:01:00',
    premiumFrom: '2026-12-08T10:01:00',
    premiumUntil: '2027-01-07T10:01:00',
  };

  function setup(result: Observable<RazorpayResult>) {
    const razorpay = { open: vi.fn(() => result) };
    const profile = { load: vi.fn() };
    const notifier = { error: vi.fn() };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: RazorpayCheckout, useValue: razorpay },
        { provide: ProfileStore, useValue: profile },
        { provide: Notifier, useValue: notifier },
      ],
    });
    const http = TestBed.inject(HttpTestingController);
    const fixture = TestBed.createComponent(BillingPage);
    fixture.detectChanges();
    http.expectOne('/api/billing').flush(overview);
    http.expectOne('/api/billing/payments').flush([]);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;

    const upgrade = () => {
      [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Upgrade'))!.click();
      http
        .expectOne({ method: 'POST', url: '/api/billing/checkout' })
        .flush({ paymentId: 9, checkoutUrl: null, razorpay: options });
      fixture.detectChanges();
    };
    return { fixture, el, http, razorpay, profile, notifier, upgrade };
  }

  it('says payments use Razorpay test mode', () => {
    const { el } = setup(of({ outcome: 'closed' }));

    expect(el.querySelector('.test-mode')?.textContent).toContain('Razorpay test mode');
  });

  it("opens Razorpay's checkout, verifies the result on the server, and shows Premium", () => {
    const { el, fixture, http, razorpay, profile, upgrade } = setup(
      of({
        outcome: 'paid',
        response: {
          razorpay_payment_id: 'pay_1',
          razorpay_order_id: 'order_1',
          razorpay_signature: 'sig',
        },
      }),
    );

    upgrade();

    expect(razorpay.open).toHaveBeenCalledWith(options);
    const verify = http.expectOne({ method: 'POST', url: '/api/billing/razorpay/verify' });
    expect(verify.request.body).toEqual({
      paymentId: 9,
      razorpayPaymentId: 'pay_1',
      razorpaySignature: 'sig',
    });
    verify.flush(paid);
    http
      .expectOne('/api/billing')
      .flush({ ...overview, premium: true, premiumUntil: paid.premiumUntil });
    http.expectOne('/api/billing/payments').flush([paid]);
    fixture.detectChanges();

    expect(el.querySelector('.banner-success')?.textContent).toContain('Payment received');
    expect(profile.load).toHaveBeenCalled();
  });

  it('treats closing the checkout as cancelled, without asking the server anything', () => {
    const { el, http, upgrade } = setup(of({ outcome: 'closed' }));

    upgrade();

    expect(el.querySelector('.banner-info')?.textContent).toContain('Checkout cancelled');
    http.verify();
  });

  it("waits for the payment when the server can't confirm it straight away", () => {
    vi.useFakeTimers();
    try {
      const { el, fixture, http, upgrade } = setup(
        of({
          outcome: 'paid',
          response: {
            razorpay_payment_id: 'pay_1',
            razorpay_order_id: 'order_1',
            razorpay_signature: 'sig',
          },
        }),
      );
      upgrade();
      http
        .expectOne('/api/billing/razorpay/verify')
        .flush({ status: 409, detail: 'Not yet' }, { status: 409, statusText: 'Conflict' });
      fixture.detectChanges();
      expect(el.textContent).toContain('Confirming your payment');

      vi.advanceTimersByTime(0);
      http.expectOne('/api/billing/payments/9').flush(paid);
      http.expectOne('/api/billing').flush(overview);
      http.expectOne('/api/billing/payments').flush([paid]);
      fixture.detectChanges();

      expect(el.querySelector('.banner-success')).not.toBeNull();
    } finally {
      vi.useRealTimers();
    }
  });

  it("explains when Razorpay's script can't be loaded", () => {
    const { notifier, upgrade } = setup(
      throwError(
        () =>
          new Error("Razorpay's checkout couldn't be loaded. Check your connection and try again."),
      ),
    );

    upgrade();

    expect(notifier.error).toHaveBeenCalledWith(expect.stringContaining("couldn't be loaded"));
  });
});
