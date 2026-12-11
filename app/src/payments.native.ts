import { initPaymentSheet, presentPaymentSheet } from '@stripe/stripe-react-native';
import type { BookingResponse } from '@/api/types';

export type PaymentOutcome = 'paid' | 'not_required' | 'cancelled' | 'failed';

/** Stripe PaymentSheet. Confirmation of the booking itself comes from the server via the webhook. */
export async function payForBooking(b: BookingResponse): Promise<{ outcome: PaymentOutcome; message?: string }> {
  if (!b.paymentClientSecret) return { outcome: 'not_required' };
  const init = await initPaymentSheet({ merchantDisplayName: 'Rated Play', paymentIntentClientSecret: b.paymentClientSecret });
  if (init.error) return { outcome: 'failed', message: init.error.message };
  const res = await presentPaymentSheet();
  if (res.error) return { outcome: res.error.code === 'Canceled' ? 'cancelled' : 'failed', message: res.error.message };
  return { outcome: 'paid' };
}
