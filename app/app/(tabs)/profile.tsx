import React from 'react';
import { Pressable, Text, View } from 'react-native';
import { useRouter } from 'expo-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api } from '@/api';
import { useAuth } from '@/auth/AuthContext';
import { qk, useMe } from '@/queries';
import { Button, Card, ConfidenceBar, Divider, H1, H2, Loading, P, Row, Screen, Sparkline, Tag } from '@/ui/kit';
import { useTheme } from '@/ui/theme';
import { dayTime, signed } from '@/ui/format';

export default function Profile() {
  const t = useTheme();
  const router = useRouter();
  const qc = useQueryClient();
  const { signOut } = useAuth();
  const me = useMe();
  const id = me.data?.playerId ?? '';
  const rating = useQuery({ queryKey: qk.rating(id), queryFn: () => api.rating(id), enabled: !!id });
  const history = useQuery({ queryKey: qk.history(id), queryFn: () => api.history(id), enabled: !!id });
  const h2h = useQuery({ queryKey: qk.h2h(id), queryFn: () => api.headToHead(id), enabled: !!id });

  if (!rating.data) return <Loading />;
  const r = rating.data;
  const hist = history.data ?? [];
  const values = [hist[0]?.before ?? r.currentRaw, ...hist.map((h) => h.after)];

  return (
    <Screen refreshing={rating.isRefetching} onRefresh={() => { rating.refetch(); history.refetch(); h2h.refetch(); }}>
      <H1>{me.data?.displayName}</H1>
      <Card tone="band">
        <Row style={{ justifyContent: 'space-between', alignItems: 'flex-end' }}>
          <View>
            <Text style={{ fontSize: 56, fontWeight: '800', color: t.skyInk, letterSpacing: -1 }}>{r.rating}</Text>
            <Text style={{ color: t.skyInk, fontSize: 16, fontWeight: '600' }}>{r.band === 'OPEN' ? 'Open' : r.band} · {r.bandLabel}</Text>
          </View>
          <Sparkline values={values} />
        </Row>
        <Row>{r.provisional ? <Tag label={`Provisional · ${r.gamesPlayed}/12 games`} tone="accent" /> : <Tag label={`${r.gamesPlayed} games`} />}
          {r.pointsToNextBand ? <Tag label={`${r.pointsToNextBand} points to next band`} /> : null}</Row>
        <Text style={{ color: t.skyInk }}>Confidence {r.confidencePercent}%</Text>
        <ConfidenceBar percent={r.confidencePercent} />
      </Card>

      <H2>Recent sessions</H2>
      {hist.length ? [...hist].reverse().slice(0, 8).map((h) => (
        <Pressable key={h.sessionId} accessibilityRole="button" onPress={() => router.push(`/reveal/${h.sessionId}`)}>
          <Row style={{ justifyContent: 'space-between', paddingVertical: 8 }}>
            <P>{dayTime(h.at)}</P>
            <P style={{ fontWeight: '700', color: h.after >= h.before ? t.win : t.loss }}>{Math.round(h.before)} → {Math.round(h.after)} ({signed(h.after - h.before)})</P>
          </Row>
          <Divider />
        </Pressable>
      )) : <P muted>Your rating history appears after your first session.</P>}

      <H2>Head to head</H2>
      {h2h.data?.length ? h2h.data.slice(0, 10).map((x) => (
        <Pressable key={x.opponentId} accessibilityRole="button" onPress={() => router.push(`/player/${x.opponentId}`)}>
          <Row style={{ justifyContent: 'space-between', paddingVertical: 8 }}>
            <P style={{ fontWeight: '600' }}>{x.displayName}</P>
            <P muted small>vs {x.against.won}–{x.against.played - x.against.won} · together {x.with.won}–{x.with.played - x.with.won}</P>
          </Row>
          <Divider />
        </Pressable>
      )) : <P muted>Records against and with everyone you've played show up here.</P>}

      <Card>
        <P small muted>How your number works: Glicko-2, shown Elo-style. Each game blends win or loss (75%) with your share of points (25%), the whole session is applied at once, and established players move at most 60 a session.</P>
      </Card>
      <Row>
        <Button title="Seasons, badges & wallet" kind="secondary" onPress={() => router.push('/growth')} />
        <Button title="Sign out" kind="secondary" onPress={signOut} />
        {api.demo ? <Button title="Reset demo data" kind="ghost" onPress={async () => { await api.demo!.reset(); qc.clear(); await signOut(); }} /> : null}
      </Row>
    </Screen>
  );
}
