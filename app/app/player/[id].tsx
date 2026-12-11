import React from 'react';
import { useLocalSearchParams } from 'expo-router';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/api';
import { qk, useMe } from '@/queries';
import { Card, ConfidenceBar, ErrorNote, H1, H2, Loading, P, Row, Screen, Tag } from '@/ui/kit';
import { useTheme } from '@/ui/theme';

export default function PlayerScreen() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const t = useTheme();
  const me = useMe();
  const player = useQuery({ queryKey: ['player', id], queryFn: () => api.player(id) });
  const mine = useQuery({ queryKey: qk.h2h(me.data?.playerId ?? ''), queryFn: () => api.headToHead(me.data!.playerId), enabled: !!me.data });
  if (!player.data) return player.error ? <Screen><ErrorNote error={player.error} /></Screen> : <Loading />;
  const p = player.data;
  const h = mine.data?.find((x) => x.opponentId === id);
  return (
    <Screen>
      <H1>{p.displayName}</H1>
      <Card tone="band">
        <P style={{ color: t.skyInk, fontSize: 44, fontWeight: '800' }}>{p.rating.rating}</P>
        <Row><Tag label={p.rating.bandLabel} />{p.rating.provisional ? <Tag label="Provisional" tone="accent" /> : null}<Tag label={`Reliability ${p.reliability}%`} /></Row>
        <P style={{ color: t.skyInk }}>Confidence {p.rating.confidencePercent}%</P>
        <ConfidenceBar percent={p.rating.confidencePercent} />
      </Card>
      <H2>You and {p.displayName}</H2>
      {h ? (
        <Card>
          <P>Against: you've won {h.against.won} of {h.against.played}</P>
          <P>As partners: you've won {h.with.won} of {h.with.played}</P>
        </Card>
      ) : <P muted>You haven't played each other yet.</P>}
    </Screen>
  );
}
