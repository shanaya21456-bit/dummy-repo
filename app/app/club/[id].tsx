import React from 'react';
import { Share, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/api';
import { qk } from '@/queries';
import { Button, Card, Divider, Empty, ErrorNote, H1, H2, Loading, P, Row, Screen, Tag } from '@/ui/kit';
import { Avatar, SessionCardView } from '@/ui/SessionCardView';
import { useTheme } from '@/ui/theme';

export default function ClubScreen() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const t = useTheme();
  const router = useRouter();
  const club = useQuery({ queryKey: qk.club(id), queryFn: () => api.club(id) });
  if (!club.data) return club.error ? <Screen><ErrorNote error={club.error} /></Screen> : <Loading />;
  const c = club.data;
  const invite = () => Share.share({ message: `Join ${c.name} on Rated Play with invite code ${c.inviteCode}` }).catch(() => undefined);

  return (
    <Screen refreshing={club.isRefetching} onRefresh={() => club.refetch()}>
      <Card tone="band">
        <H1 style={{ color: t.skyInk }}>{c.name}</H1>
        <P style={{ color: t.skyInk }}>{c.memberCount} members · {c.city}</P>
        <P style={{ color: t.skyInk, fontWeight: '700', fontSize: 20 }}>Invite code {c.inviteCode}</P>
        <Row><Button title="Invite players" onPress={invite} /><Button title="Host a club session" kind="secondary" onPress={() => router.push(`/host/new?clubId=${c.id}`)} /></Row>
      </Card>
      <H2>Club sessions</H2>
      {c.sessions.length ? c.sessions.map((s) => <SessionCardView key={s.sessionId} s={s} showDate onPress={() => router.push(`/session/${s.sessionId}`)} />)
        : <Empty title="No club sessions yet" body="Host one. Only members can see and book it, and it uses the same rotation and ratings." />}
      <H2>Members</H2>
      {c.members.map((m, i) => (
        <View key={m.playerId}>
          <Row style={{ justifyContent: 'space-between', paddingVertical: 6 }}>
            <Row><P muted style={{ width: 22 }}>{i + 1}</P><Avatar name={m.displayName} size={30} /><P style={{ fontWeight: '600' }}>{m.displayName}</P></Row>
            <Row>{m.provisional ? <Tag label="Provisional" tone="accent" /> : null}<P style={{ fontWeight: '700' }}>{m.rating}</P></Row>
          </Row>
          <Divider />
        </View>
      ))}
    </Screen>
  );
}
