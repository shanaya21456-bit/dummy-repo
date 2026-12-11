import type { BookingResponse } from '@/api/types';

export type PaymentOutcome = 'paid' | 'not_required' | 'cancelled' | 'failed';

/** Web preview: no card payments; the demo backend confirms seats without charging. */
export async function payForBooking(b: BookingResponse): Promise<{ outcome: PaymentOutcome; message?: string }> {
  if (!b.paymentClientSecret) return { outcome: 'not_required' };
  return { outcome: 'failed', message: 'Card payments work in the iOS and Android app.' };
}
