import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { skipErrorToast } from '../http/http-context';
import { apiUrl } from './api-url';
import { BillingOverview, CheckoutResponse, Payment, RazorpayVerifyRequest } from './models';

@Injectable({ providedIn: 'root' })
export class BillingApi {
  private readonly http = inject(HttpClient);
  private readonly baseUrl = apiUrl('/api/billing');

  overview(): Observable<BillingOverview> {
    return this.http.get<BillingOverview>(this.baseUrl);
  }

  /** Starts a checkout: send the user to `checkoutUrl`, or open Razorpay with `razorpay`. */
  checkout(plan: string): Observable<CheckoutResponse> {
    return this.http.post<CheckoutResponse>(`${this.baseUrl}/checkout`, { plan });
  }

  history(): Observable<Payment[]> {
    return this.http.get<Payment[]>(`${this.baseUrl}/payments`);
  }

  payment(paymentId: number): Observable<Payment> {
    return this.http.get<Payment>(`${this.baseUrl}/payments/${paymentId}`, {
      context: skipErrorToast(),
    });
  }

  /** The simulated checkout page: what is being paid for. */
  checkoutSession(sessionId: string): Observable<Payment> {
    return this.http.get<Payment>(`${this.baseUrl}/checkout/${encodeURIComponent(sessionId)}`, {
      context: skipErrorToast(),
    });
  }

  /** After Razorpay's checkout reports success: the server checks it with Razorpay and completes the payment. */
  verifyRazorpay(request: RazorpayVerifyRequest): Observable<Payment> {
    return this.http.post<Payment>(`${this.baseUrl}/razorpay/verify`, request, {
      context: skipErrorToast(), // on failure the page waits for the payment instead
    });
  }

  simulate(sessionId: string, outcome: 'PAY' | 'CANCEL'): Observable<Payment> {
    return this.http.post<Payment>(
      `${this.baseUrl}/checkout/${encodeURIComponent(sessionId)}/simulate`,
      { outcome },
    );
  }
}
