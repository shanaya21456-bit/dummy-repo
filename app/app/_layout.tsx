import React, { useEffect } from 'react';
import { Text, View } from 'react-native';
import { Stack, useRouter, useSegments } from 'expo-router';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { SafeAreaProvider } from 'react-native-safe-area-context';
import { StatusBar } from 'expo-status-bar';
import { AuthProvider, useAuth } from '@/auth/AuthContext';
import { useMe } from '@/queries';
import { useTheme } from '@/ui/theme';
import { Loading } from '@/ui/kit';
import { StripeRoot } from '@/StripeRoot';
import { api } from '@/api';

const queryClient = new QueryClient({ defaultOptions: { queries: { retry: 1, staleTime: 15_000 } } });

/** Routes people to sign-in, onboarding or the app depending on where they are. */
function Gate() {
  const { status } = useAuth();
  const me = useMe();
  const segments = useSegments();
  const router = useRouter();
  const t = useTheme();
  const first = segments[0] as string | undefined;

  useEffect(() => {
    if (status === 'loading') return;
    if (status === 'signedOut') { if (first !== 'sign-in') router.replace('/sign-in'); return; }
    if (!me.data) return;
    if (!me.data.onboarded) { if (first !== 'onboarding') router.replace('/onboarding'); return; }
    if (first === 'sign-in' || first === 'onboarding') router.replace('/');
  }, [status, me.data, first, router]);

  if (status === 'loading' || (status === 'signedIn' && me.isLoading)) return <Loading />;

  return (
    <View style={{ flex: 1, backgroundColor: t.bg }}>
      {api.kind === 'demo' ? (
        <View style={{ backgroundColor: t.accent, paddingVertical: 4 }}>
          <Text style={{ color: '#fff', textAlign: 'center', fontSize: 12, fontWeight: '600' }}>Demo mode · other players are simulated · no payments taken</Text>
        </View>
      ) : null}
      <Stack screenOptions={{ headerStyle: { backgroundColor: t.bg }, headerTintColor: t.ink, headerShadowVisible: false, contentStyle: { backgroundColor: t.bg } }}>
        <Stack.Screen name="(tabs)" options={{ headerShown: false }} />
        <Stack.Screen name="sign-in" options={{ headerShown: false }} />
        <Stack.Screen name="onboarding" options={{ title: 'Your level', headerBackVisible: false }} />
        <Stack.Screen name="session/[id]" options={{ title: 'Session' }} />
        <Stack.Screen name="live/[id]" options={{ title: 'Live session' }} />
        <Stack.Screen name="reveal/[id]" options={{ title: 'Rating reveal' }} />
        <Stack.Screen name="club/[id]" options={{ title: 'Club' }} />
        <Stack.Screen name="player/[id]" options={{ title: 'Player' }} />
        <Stack.Screen name="request" options={{ title: 'Request a session' }} />
        <Stack.Screen name="host/new" options={{ title: 'Host a session' }} />
      </Stack>
      <StatusBar style="auto" />
    </View>
  );
}

export default function RootLayout() {
  return (
    <SafeAreaProvider>
      <QueryClientProvider client={queryClient}>
        <AuthProvider>
          <StripeRoot>
            <Gate />
          </StripeRoot>
        </AuthProvider>
      </QueryClientProvider>
    </SafeAreaProvider>
  );
}
