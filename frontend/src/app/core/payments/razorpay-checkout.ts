import { DOCUMENT } from '@angular/common';
import { Injectable, inject } from '@angular/core';
import { Observable, from, switchMap } from 'rxjs';
import { RazorpayCheckoutOptions } from '../api/models';

const SCRIPT_URL = 'https://checkout.razorpay.com/v1/checkout.js';

/** What checkout.js passes to `handler` after a successful payment. */
export interface RazorpaySuccess {
  razorpay_payment_id: string;
  razorpay_order_id: string;
  razorpay_signature: string;
}

export type RazorpayResult = { outcome: 'paid'; response: RazorpaySuccess } | { outcome: 'closed' };

/** The parts of checkout.js's options and instance this app uses. */
interface RazorpayOptions {
  key: string;
  amount: number;
  currency: string;
  name: string;
  description: string;
  order_id: string;
  prefill: { name: string; email: string };
  theme: { color: string };
  handler: (response: RazorpaySuccess) => void;
  modal: { ondismiss: () => void };
}

interface RazorpayInstance {
  open(): void;
}

type RazorpayConstructor = new (options: RazorpayOptions) => RazorpayInstance;

/**
 * Razorpay's checkout, opened inside the app (it's a popup, not a page to redirect to). The
 * script is loaded from Razorpay the first time it's needed, so pages that never pay don't load it.
 */
@Injectable({ providedIn: 'root' })
export class RazorpayCheckout {
  private readonly document = inject(DOCUMENT);
  private script?: Promise<RazorpayConstructor>;

  /**
   * Opens the checkout for a server-created order. Emits once: `paid` with what Razorpay returned
   * (to be verified on the server), or `closed` if the user closed it without paying. A failed
   * attempt doesn't end it: Razorpay shows the error and lets the user try again.
   */
  open(checkout: RazorpayCheckoutOptions): Observable<RazorpayResult> {
    return from(this.load()).pipe(
      switchMap(
        (Razorpay) =>
          new Observable<RazorpayResult>((subscriber) => {
            let paid = false;
            new Razorpay({
              key: checkout.keyId,
              amount: checkout.amount,
              currency: checkout.currency,
              name: checkout.name,
              description: checkout.description,
              order_id: checkout.orderId,
              prefill: { name: checkout.prefillName, email: checkout.prefillEmail },
              theme: { color: '#4f46e5' },
              handler: (response) => {
                paid = true;
                subscriber.next({ outcome: 'paid', response });
                subscriber.complete();
              },
              modal: {
                ondismiss: () => {
                  if (!paid) {
                    subscriber.next({ outcome: 'closed' });
                    subscriber.complete();
                  }
                },
              },
            }).open();
          }),
      ),
    );
  }

  private load(): Promise<RazorpayConstructor> {
    const window = this.document.defaultView as
      (Window & { Razorpay?: RazorpayConstructor }) | null;
    if (window?.Razorpay) {
      return Promise.resolve(window.Razorpay);
    }
    this.script ??= new Promise<RazorpayConstructor>((resolve, reject) => {
      const script = this.document.createElement('script');
      script.src = SCRIPT_URL;
      script.async = true;
      script.onload = () =>
        window?.Razorpay ? resolve(window.Razorpay) : reject(new Error('Razorpay did not load'));
      script.onerror = () => {
        this.script = undefined; // let the next click try again
        script.remove();
        reject(
          new Error("Razorpay's checkout couldn't be loaded. Check your connection and try again."),
        );
      };
      this.document.head.appendChild(script);
    });
    return this.script;
  }
}
