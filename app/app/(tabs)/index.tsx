import React, { useState } from 'react';
import { useRouter } from 'expo-router';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/api';
import { qk, useMe } from '@/queries';
import { Button, Card, Chip, Empty, ErrorNote, H1, H2, Loading, P, Row, Screen } from '@/ui/kit';
import { SessionCardView } from '@/ui/SessionCardView';
import { dayKey } from '@/ui/format';

export default function Discover() {
  const router = useRouter();
  const me = useMe();
  const city = me.data?.city ?? 'London';
  const [eligibleOnly, setEligibleOnly] = useState(true);
  const sessions = useQuery({ queryKey: qk.discover(city, eligibleOnly), queryFn: () => api.discover(city, 7, eligibleOnly) });
  const rating = useQuery({ queryKey: qk.rating(me.data?.playerId ?? ''), queryFn: () => api.rating(me.data!.playerId), enabled: !!me.data });
  const requests = useQuery({ queryKey: qk.requests(city), queryFn: () => api.sessionRequests(city) });

  if (sessions.isLoading) return <Loading />;
  const byDay = new Map<string, typeof sessions.data>();
  (sessions.data ?? []).forEach((s) => byDay.set(dayKey(s.startsAt), [...(byDay.get(dayKey(s.startsAt)) ?? []), s]));

  return (
    <Screen refreshing={sessions.isRefetching} onRefresh={() => sessions.refetch()}>
      <H1>Sessions you can join</H1>
      <P muted>{city}{rating.data ? ` · your rating ${rating.data.rating} (${rating.data.bandLabel})` : ''}</P>
      <Row>
        <Chip label="At my level" selected={eligibleOnly} onPress={() => setEligibleOnly(true)} />
        <Chip label="All sessions" selected={!eligibleOnly} onPress={() => setEligibleOnly(false)} />
      </Row>
      <ErrorNote error={sessions.error} />
      {[...byDay.entries()].map(([day, list]) => (
        <React.Fragment key={day}>
          <H2 style={{ marginTop: 6 }}>{day}</H2>
          {list!.map((s) => <SessionCardView key={s.sessionId} s={s} onPress={() => router.push(`/session/${s.sessionId}`)} />)}
        </React.Fragment>
      ))}
      {!sessions.data?.length ? <Empty title="No sessions at your level this week" body="Request one at a venue and time that suits you. It goes ahead once 4 players commit." /> : null}
      <Card tone="band">
        <H2>Nothing that fits?</H2>
        <P>Pick a venue and time. When 4 players at your level are in, the session is created and you're booked.</P>
        {requests.data?.length ? <P small>{requests.data.length} open request{requests.data.length > 1 ? 's' : ''} near you.</P> : null}
        <Row><Button title="Request a session" onPress={() => router.push('/request')} /><Button title="Host one" kind="secondary" onPress={() => router.push('/host/new')} /></Row>
      </Card>
    </Screen>
  );
}
