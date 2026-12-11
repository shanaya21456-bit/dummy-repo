import React from 'react';
import { useRouter } from 'expo-router';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/api';
import { qk } from '@/queries';
import { Empty, ErrorNote, H1, H2, Loading, Screen, Button } from '@/ui/kit';
import { SessionCardView } from '@/ui/SessionCardView';

export default function MyGames() {
  const router = useRouter();
  const games = useQuery({ queryKey: qk.myGames, queryFn: api.myGames });
  if (games.isLoading) return <Loading />;
  const list = games.data ?? [];
  const live = list.filter((g) => g.session.status === 'IN_PROGRESS');
  const upcoming = list.filter((g) => ['OPEN', 'FULL'].includes(g.session.status)).reverse();
  const past = list.filter((g) => g.session.status === 'COMPLETED');

  const section = (title: string, items: typeof list, to: (id: string) => string) => items.length ? (
    <>
      <H2 style={{ marginTop: 6 }}>{title}</H2>
      {items.map((g) => <SessionCardView key={g.session.sessionId} s={g.session} showDate onPress={() => router.push(to(g.session.sessionId) as never)} />)}
    </>
  ) : null;

  return (
    <Screen refreshing={games.isRefetching} onRefresh={() => games.refetch()}>
      <H1>My games</H1>
      <ErrorNote error={games.error} />
      {section('Live now', live, (id) => `/live/${id}`)}
      {section('Coming up', upcoming, (id) => `/session/${id}`)}
      {section('Played', past, (id) => `/reveal/${id}`)}
      {!list.length ? <Empty title="No games yet" body="Book a session at your level and it shows up here." action={<Button title="Find a session" onPress={() => router.push('/')} />} /> : null}
    </Screen>
  );
}
