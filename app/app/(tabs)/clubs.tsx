import React, { useState } from 'react';
import { Pressable, Text } from 'react-native';
import { useRouter } from 'expo-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/api';
import { qk, useMe } from '@/queries';
import { Button, Card, Empty, ErrorNote, Field, H1, H2, Loading, P, Row, Screen } from '@/ui/kit';
import { useTheme } from '@/ui/theme';

export default function Clubs() {
  const t = useTheme();
  const router = useRouter();
  const qc = useQueryClient();
  const me = useMe();
  const clubs = useQuery({ queryKey: qk.clubs, queryFn: api.clubs });
  const [code, setCode] = useState('');
  const [name, setName] = useState('');
  const [busy, setBusy] = useState<'join' | 'create' | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [hint, setHint] = useState<string | null>(null);

  const act = async (kind: 'join' | 'create') => {
    if (kind === 'join' && code.trim().length < 4) { setHint('Enter the invite code from your group admin'); return; }
    if (kind === 'create' && name.trim().length < 3) { setHint('Give your club a name of at least 3 characters'); return; }
    setBusy(kind); setError(null); setHint(null);
    try {
      const club = kind === 'join' ? await api.joinClub(code) : await api.createClub(name, me.data?.city ?? 'London');
      await qc.invalidateQueries({ queryKey: qk.clubs });
      setCode(''); setName('');
      router.push(`/club/${club.id}`);
    } catch (e) { setError(e); } finally { setBusy(null); }
  };

  if (clubs.isLoading) return <Loading />;
  return (
    <Screen refreshing={clubs.isRefetching} onRefresh={() => clubs.refetch()}>
      <H1>Clubs</H1>
      <P muted>Private groups that run their own rated sessions. Bring your WhatsApp group over: no more chasing payments or sorting who plays with whom.</P>
      {(clubs.data ?? []).map((c) => (
        <Pressable key={c.id} accessibilityRole="button" onPress={() => router.push(`/club/${c.id}`)} style={{ backgroundColor: t.card, borderRadius: 16, padding: 16 }}>
          <Text style={{ fontSize: 20, fontWeight: '700', color: t.ink }}>{c.name}</Text>
          <Text style={{ color: t.muted }}>{c.memberCount} members · {c.city}{c.isAdmin ? ' · you run it' : ''}</Text>
        </Pressable>
      ))}
      {!clubs.data?.length ? <Empty title="You're not in a club yet" body={'Join with an invite code, or start one for your group.' + (api.kind === 'demo' ? ' Try the code SMASH1.' : '')} /> : null}
      <Card>
        <H2>Join with a code</H2>
        <Field label="Invite code" value={code} onChangeText={(v) => { setCode(v.toUpperCase()); setHint(null); }} autoCapitalize="characters" placeholder="SMASH1" maxLength={12} />
        <Button title="Join club" onPress={() => act('join')} loading={busy === 'join'} />
      </Card>
      <Card>
        <H2>Start a club</H2>
        <Field label="Club name" value={name} onChangeText={(v) => { setName(v); setHint(null); }} placeholder="Tuesday Night Badminton" maxLength={50} />
        <Button title="Create club" kind="secondary" onPress={() => act('create')} loading={busy === 'create'} />
      </Card>
      {hint ? <P style={{ color: t.loss }}>{hint}</P> : null}
      <ErrorNote error={error} />
    </Screen>
  );
}
