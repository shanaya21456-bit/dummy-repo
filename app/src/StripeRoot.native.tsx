import React from 'react';
import { StripeProvider } from '@stripe/stripe-react-native';

export function StripeRoot({ children }: { children: React.ReactElement }) {
  const key = process.env.EXPO_PUBLIC_STRIPE_PUBLISHABLE_KEY;
  return key ? <StripeProvider publishableKey={key} merchantIdentifier="merchant.com.ratedplay">{children}</StripeProvider> : children;
}
