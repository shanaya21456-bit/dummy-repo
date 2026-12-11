import React, { useEffect, useState } from 'react';
import { Pressable, Text, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api, ApiError } from '@/api';
import { scoreQueue } from '@/offline';
import { qk, useMe } from '@/queries';
import { Button, Card, Divider, ErrorNote, H1, H2, Loading, P, Row, Screen, Tag } from '@/ui/kit';
import { useRoundTimer } from '@/ui/useRoundTimer';
import { newKey } from '@/ui/format';
import { useTheme } from '@/ui/theme';

function Stepper({ value, onChange, label }: { value: number; onChange: (v: number) => void; label: string }) {
  const t = useTheme();
  const btn = (txt: string, d: number) => (
    <Pressable accessibilityRole="button" accessibilityLabel={`${label} ${d > 0 ? 'plus' : 'minus'} one`} onPress={() => onChange(Math.max(0, Math.min(15, value + d)))}
      style={{ width: 52, height: 52, borderRadius: 14, backgroundColor: t.bg, alignItems: 'center', justifyContent: 'center' }}>
      <Text style={{ fontSize: 26, fontWeight: '700', color: t.ink }}>{txt}</Text>
    </Pressable>
  );
  return <Row style={{ justifyContent: 'center', gap: 8 }}>{btn('−', -1)}<Text accessibilityLabel={`${label} ${value}`} style={{ fontSize: 48, fontWeight: '800', minWidth: 70, textAlign: 'center', color: t.skyInk }}>{value}</Text>{btn('+', 1)}</Row>;
}

export default function Live() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const t = useTheme();
  const router = useRouter();
  const qc = useQueryClient();
  const me = useMe();
  const myId = me.data?.playerId ?? '';
  const rot = useQuery({ queryKey: qk.rotation(id), queryFn: () => api.rotation(id), refetchInterval: 4000 });
  const [draft, setDraft] = useState<[number, number]>([0, 0]);
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<unknown>(null);
  const [pending, setPending] = useState(0);
  const current = rot.data?.rounds.find((r) => r.round === rot.data?.currentRound) ?? null;
  const timer = useRoundTimer(current?.gameId ?? null);

  useEffect(() => { setDraft([0, 0]); setError(null); }, [current?.gameId]);
  useEffect(() => {
    const tick = () => scoreQueue.flush().then((n) => { setPending(n); if (!n) qc.invalidateQueries({ queryKey: qk.rotation(id) }); }).catch(() => undefined);
    tick();
    const iv = setInterval(tick, 10_000);
    return () => clearInterval(iv);
  }, [id, qc]);

  if (rot.isLoading || !rot.data) return rot.error ? <Screen><ErrorNote error={rot.error} /></Screen> : <Loading />;
  const r = rot.data;
  const name = (pid: string) => (pid === myId ? 'You' : r.names[pid] ?? 'Player');
  const team = (ids: string[]) => ids.map(name).join(' & ');
  const isHost = r.hostId === myId;
  const inGame = current ? [...current.teamA, ...current.teamB].includes(myId) : false;
  const iAmOpponentOfSubmitter = current?.submittedBy ? current.teamA.includes(myId) !== current.teamA.includes(current.submittedBy) && inGame : false;

  const act = async (label: string, fn: () => Promise<unknown>) => {
    setBusy(label); setError(null);
    try { await fn(); await qc.invalidateQueries({ queryKey: qk.rotation(id) }); } catch (e) { setError(e); } finally { setBusy(null); }
  };
  const submit = () => act('submit', async () => {
    if (draft[0] === draft[1]) throw new ApiError(422, 'INVALID_SCORE', "Games can't end tied. Play a sudden point.");
    const res = await scoreQueue.submit({ gameId: current!.gameId, sessionId: id, scoreA: draft[0], scoreB: draft[1], submissionId: newKey() });
    if (res === 'queued') setPending((n) => n + 1);
  });

  if (r.status === 'COMPLETED') {
    return (
      <Screen>
        <H1>That's the session</H1>
        <P muted>Ratings are being worked out for everyone. They're applied once, against where you started tonight.</P>
        <Button title="See your rating reveal" onPress={() => router.replace(`/reveal/${id}`)} />
      </Screen>
    );
  }

  return (
    <Screen refreshing={rot.isRefetching} onRefresh={() => rot.refetch()}>
      {pending ? <Card><P style={{ fontWeight: '600' }}>{pending} score{pending > 1 ? 's' : ''} saved on this phone. They'll sync when you're back online.</P></Card> : null}
      {current ? (
        <Card tone="band" style={{ gap: 12 }}>
          <Row style={{ justifyContent: 'space-between' }}>
            <H1 style={{ color: t.skyInk }}>Round {current.round} of {r.totalRounds}</H1>
            <Pressable accessibilityRole="button" accessibilityLabel={timer.running ? 'Pause timer' : 'Start timer'} onPress={timer.running ? timer.pause : timer.start}
              style={{ backgroundColor: timer.finished ? t.loss : t.bg, borderRadius: 12, paddingHorizontal: 14, minHeight: 44, justifyContent: 'center' }}>
              <Text style={{ fontSize: 22, fontWeight: '800', color: timer.finished ? '#fff' : t.ink, fontVariant: ['tabular-nums'] }}>{timer.finished ? 'Time!' : timer.label}</Text>
            </Pressable>
          </Row>
          {timer.finished ? <P style={{ color: t.skyInk, fontWeight: '600' }}>Buzzer: highest score wins. If it's tied, play one sudden point.</P> : null}
          <View style={{ gap: 10 }}>
            <Text style={{ textAlign: 'center', fontSize: 20, fontWeight: '700', color: t.skyInk }}>{team(current.teamA)}</Text>
            {inGame && ['SCHEDULED', 'DISPUTED', 'NEEDS_HOST'].includes(current.status) ? <Stepper label="Team A" value={draft[0]} onChange={(v) => setDraft([v, draft[1]])} /> : null}
            <Text style={{ textAlign: 'center', color: t.skyInk, fontSize: 15 }}>{current.scoreA != null ? `${current.scoreA} – ${current.scoreB}` : 'vs'}</Text>
            {inGame && ['SCHEDULED', 'DISPUTED', 'NEEDS_HOST'].includes(current.status) ? <Stepper label="Team B" value={draft[1]} onChange={(v) => setDraft([draft[0], v])} /> : null}
            <Text style={{ textAlign: 'center', fontSize: 20, fontWeight: '700', color: t.skyInk }}>{team(current.teamB)}</Text>
          </View>
          {current.resting.length ? <P style={{ color: t.skyInk, textAlign: 'center' }}>Resting: {current.resting.map(name).join(', ')}</P> : null}

          {inGame && ['SCHEDULED', 'DISPUTED', 'NEEDS_HOST'].includes(current.status) ? (
            <Button title="Submit score" onPress={submit} loading={busy === 'submit'} />
          ) : null}
          {current.status === 'SUBMITTED' && iAmOpponentOfSubmitter ? (
            <Row>
              <Button title={`Confirm ${current.scoreA}–${current.scoreB}`} onPress={() => act('confirm', () => api.confirmScore(current.gameId))} loading={busy === 'confirm'} />
              <Button title="Dispute" kind="secondary" onPress={() => act('dispute', () => api.disputeScore(current.gameId))} loading={busy === 'dispute'} />
            </Row>
          ) : null}
          {current.status === 'SUBMITTED' && !iAmOpponentOfSubmitter ? <P style={{ color: t.skyInk }}>Waiting for an opponent to confirm. After 10 minutes the host decides.</P> : null}
          {['DISPUTED', 'NEEDS_HOST'].includes(current.status) ? <P style={{ color: t.skyInk }}>The host will settle this score.</P> : null}
          {!inGame && current.status === 'SCHEDULED' ? <P style={{ color: t.skyInk, fontWeight: '600' }}>{isHost ? 'This game is being played now.' : "You're resting this round."}</P> : null}
          {api.demo && !inGame ? <Button title="Demo: play the other games" kind="secondary" onPress={() => act('sim', () => api.demo!.playOtherGames(id))} loading={busy === 'sim'} /> : null}
          {isHost && current.status !== 'SCHEDULED' && current.scoreA != null ? (
            <Button title={`Host: accept ${current.scoreA}–${current.scoreB}`} kind="ghost" onPress={() => act('resolve', () => api.resolveScore(current.gameId, current.scoreA!, current.scoreB!))} loading={busy === 'resolve'} />
          ) : null}
          <ErrorNote error={error} />
        </Card>
      ) : null}

      <H2>Rotation</H2>
      {r.rounds.map((g) => (
        <View key={g.gameId}>
          <Row style={{ paddingVertical: 6, alignItems: 'flex-start' }}>
            <Text style={{ width: 28, fontWeight: '700', color: g.round === r.currentRound ? t.accent : t.muted }}>{g.round}</Text>
            <View style={{ flex: 1 }}>
              <Text style={{ color: t.ink, fontWeight: g.round === r.currentRound ? '700' : '400' }}>{team(g.teamA)}  {g.status === 'CONFIRMED' ? `${g.scoreA}–${g.scoreB}` : 'vs'}  {team(g.teamB)}</Text>
              {g.resting.length ? <Text style={{ color: t.muted, fontSize: 13 }}>Resting: {g.resting.map(name).join(', ')}</Text> : null}
            </View>
          </Row>
          <Divider />
        </View>
      ))}
      {r.mode === 'CLIMB' && r.rounds.length < r.totalRounds ? <P muted small>Climb mode: the next round is paired from the standings once this one is confirmed.</P> : null}

      <H2>Standings</H2>
      {r.standings.map((st, i) => (
        <Row key={st.playerId} style={{ justifyContent: 'space-between', paddingVertical: 4 }}>
          <P style={{ fontWeight: st.playerId === myId ? '700' : '400' }}>{i + 1}. {name(st.playerId)}</P>
          <Row><Tag label={`${st.wins}–${st.played - st.wins}`} /><P muted>{st.pointDifference > 0 ? '+' : ''}{st.pointDifference}</P></Row>
        </Row>
      ))}
      <P muted small>Ratings don't change during the session. Everything is applied once at the end.</P>
      {isHost ? <Button title="End session now" kind="danger" onPress={() => act('end', () => api.completeSession(id))} loading={busy === 'end'} /> : null}
    </Screen>
  );
}
