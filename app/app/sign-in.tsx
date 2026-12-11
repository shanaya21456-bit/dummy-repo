import React, { useState } from 'react';
import { KeyboardAvoidingView, Platform, View } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import { api } from '@/api';
import { useAuth } from '@/auth/AuthContext';
import { Button, Card, ErrorNote, Field, H1, P } from '@/ui/kit';
import { useTheme } from '@/ui/theme';

export default function SignIn() {
  const t = useTheme();
  const { signIn } = useAuth();
  const [phone, setPhone] = useState('');
  const [code, setCode] = useState('');
  const [step, setStep] = useState<'phone' | 'code'>('phone');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(null);
  const [fieldError, setFieldError] = useState<string | null>(null);

  const send = async () => {
    if (!/^\+?[0-9 ]{7,16}$/.test(phone.trim())) { setFieldError('Enter your mobile number, for example +44 7700 900123'); return; }
    setBusy(true); setError(null);
    try { await api.requestOtp(phone.trim()); setStep('code'); } catch (e) { setError(e); } finally { setBusy(false); }
  };
  const verify = async () => {
    if (!/^[0-9]{6}$/.test(code.trim())) { setFieldError('Enter the 6-digit code'); return; }
    setBusy(true); setError(null);
    try { const res = await api.verifyOtp(phone.trim(), code.trim()); await signIn(res.token, res.playerId); } catch (e) { setError(e); } finally { setBusy(false); }
  };

  return (
    <SafeAreaView style={{ flex: 1, backgroundColor: t.band }}>
      <KeyboardAvoidingView behavior={Platform.OS === 'ios' ? 'padding' : undefined} style={{ flex: 1, justifyContent: 'center', padding: 20, maxWidth: 520, width: '100%', alignSelf: 'center', gap: 18 }}>
        <View style={{ gap: 6 }}>
          <H1 style={{ fontSize: 44, color: t.skyInk }}>Rated Play</H1>
          <P style={{ color: t.skyInk, fontSize: 18 }}>Six games in two hours, everyone at your level.</P>
        </View>
        <Card style={{ backgroundColor: t.bg, gap: 14 }}>
          {step === 'phone' ? (
            <>
              <Field label="Mobile number" value={phone} onChangeText={(v) => { setPhone(v); setFieldError(null); }} keyboardType="phone-pad"
                autoComplete="tel" placeholder="+44 7700 900123" error={fieldError} onSubmitEditing={send} />
              <Button title="Send code" onPress={send} loading={busy} />
            </>
          ) : (
            <>
              <P muted small>We sent a 6-digit code to {phone}.{api.kind === 'demo' ? ' In demo mode it is 123456.' : ''}</P>
              <Field label="Code" value={code} onChangeText={(v) => { setCode(v); setFieldError(null); }} keyboardType="number-pad"
                autoComplete="one-time-code" maxLength={6} placeholder="123456" error={fieldError} onSubmitEditing={verify} />
              <Button title="Sign in" onPress={verify} loading={busy} />
              <Button title="Use a different number" kind="ghost" onPress={() => { setStep('phone'); setCode(''); }} />
            </>
          )}
          <ErrorNote error={error} />
        </Card>
      </KeyboardAvoidingView>
    </SafeAreaView>
  );
}
