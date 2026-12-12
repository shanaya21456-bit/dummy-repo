import React from 'react';
import { useQuery } from '@tanstack/react-query';
import { api } from '@/api';
import { useMe } from '@/queries';
import { Card, H1, H2, Loading, P, Screen, Tag } from '@/ui/kit';

/** Growth hub (roadmap Phases 2-4): season, badges, streak, wallet, premium, coaches. */
export default function Growth() {
  const me = useMe();
  const id = me.data?.playerId ?? '';
  const season = useQuery({ queryKey: ['growth', 'season'], queryFn: () => api.currentSeason() });
  const badges = useQuery({ queryKey: ['growth', 'badges'], queryFn: () => api.myBadges(), enabled: !!id });
  const streak = useQuery({ queryKey: ['growth', 'streak'], queryFn: () => api.myStreak(), enabled: !!id });
  const wallet = useQuery({ queryKey: ['growth', 'wallet'], queryFn: () => api.wallet(), enabled: !!id });
  const premium = useQuery({ queryKey: ['growth', 'premium'], queryFn: () => api.premium(), enabled: !!id });
  const coaches = useQuery({ queryKey: ['growth', 'coaches'], queryFn: () => api.coaches() });

  if (!season.data) return <Loading />;
  const s = season.data;

  return (
    <Screen>
      <H1>Growth</H1>
      <Card>
        <H2>{s.name}</H2>
        <P muted>Ends {new Date(s.endsAt).toLocaleDateString()} · ratings pull 25% toward the mean at season end.</P>
      </Card>

      <H2>Badges &amp; streak</H2>
      <Card>
        <P>{badges.data?.length ? badges.data.join(' · ') : 'No badges yet — play 50 sessions for your first.'}</P>
        <P muted>{streak.data ? `${streak.data.weeks} week streak` : ''}</P>
      </Card>

      <H2>Wallet &amp; Premium</H2>
      <Card>
        <P>Balance: £{((wallet.data?.balanceMinor ?? 0) / 100).toFixed(2)}</P>
        {premium.data?.active ? <Tag label="Premium active" tone="accent" /> : <P muted>Premium: 24h early booking, free cancellations, monthly guest pass.</P>}
      </Card>

      <H2>Coaches</H2>
      {coaches.data?.length ? coaches.data.map((c) => (
        <Card key={c.id}>
          <P style={{ fontWeight: '700' }}>{c.displayName}</P>
          <P muted>{c.bio} · £{(c.priceMinor / 100).toFixed(2)} / hour</P>
        </Card>
      )) : <P muted>No coaches listed yet.</P>}
    </Screen>
  );
}
