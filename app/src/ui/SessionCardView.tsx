import React from 'react';
import { Pressable, Text, View } from 'react-native';
import type { SessionCard } from '@/api/types';
import { bandByCode } from '@/engine/bands';
import { money, time } from './format';
import { Row, Tag } from './kit';
import { useTheme } from './theme';

export function Avatar({ name, rating, size = 34 }: { name: string; rating?: number; size?: number }) {
  const t = useTheme();
  return (
    <View style={{ alignItems: 'center', width: size + 12 }}>
      <View style={{ width: size, height: size, borderRadius: size / 2, backgroundColor: t.sky, alignItems: 'center', justifyContent: 'center' }}>
        <Text style={{ color: '#0b2540', fontWeight: '700', fontSize: size * 0.38 }}>{name.slice(0, 2).toUpperCase()}</Text>
      </View>
      {rating ? <Text style={{ fontSize: 11, color: t.muted, marginTop: 2 }}>{rating}</Text> : null}
    </View>
  );
}

export function SessionCardView({ s, onPress, showDate }: { s: SessionCard; onPress: () => void; showDate?: boolean }) {
  const t = useTheme();
  const band = bandByCode(s.band);
  const full = s.spotsLeft <= 0;
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={`${band.label} session at ${s.venueName}, ${time(s.startsAt)}`} onPress={onPress}
      style={({ pressed }) => ({ backgroundColor: t.card, borderRadius: 16, padding: 16, gap: 10, opacity: pressed ? 0.85 : 1 })}>
      <Row style={{ justifyContent: 'space-between' }}>
        <View style={{ flexShrink: 1 }}>
          <Text style={{ fontSize: 22, fontWeight: '700', color: t.ink }}>
            {showDate ? new Date(s.startsAt).toLocaleDateString('en-GB', { weekday: 'short', day: 'numeric', month: 'short' }) + ' · ' : ''}{time(s.startsAt)}
          </Text>
          <Text style={{ color: t.muted, fontSize: 14 }}>{s.venueName} · {s.courtLabel}</Text>
        </View>
        <Text style={{ fontSize: 18, fontWeight: '700', color: t.ink }}>{money(s.priceMinor, s.currency)}</Text>
      </Row>
      <Row>
        <Tag label={`${band.code === 'OPEN' ? 'Open' : band.code} · ${band.label}`} />
        <Tag label={s.mode === 'LADDER' ? 'Ladder' : 'Climb'} />
        {s.clubName ? <Tag label={s.clubName} /> : null}
        {s.status === 'IN_PROGRESS' ? <Tag label="Live" tone="accent" /> : full ? <Tag label="Full · waitlist" tone="loss" /> : <Tag label={`${s.spotsLeft} of ${s.capacity} left`} tone="win" />}
      </Row>
      {s.roster.length ? <Row style={{ gap: 2 }}>{s.roster.map((r) => <Avatar key={r.playerId} name={r.displayName} rating={r.rating} size={30} />)}</Row> : null}
    </Pressable>
  );
}
