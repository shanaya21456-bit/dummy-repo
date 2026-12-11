import React, { useEffect, useRef, useState } from 'react';
import { Animated, Text, View } from 'react-native';
import { useLocalSearchParams, useRouter } from 'expo-router';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import { api, ApiError } from '@/api';
import { qk, useMe } from '@/queries';
import { bandByCode, bandOf, pointsToNextBand } from '@/engine/bands';
import { Button, Card, H1, H2, Loading, P, Row, Screen, Tag } from '@/ui/kit';
import { signed } from '@/ui/format';
import { useTheme } from '@/ui/theme';

/** The post-session dopamine moment (spec §4.5): animated count, then each game's contribution. */
export default function Reveal() {
  const { id } = useLocalSearchParams<{ id: string }>();
  const t = useTheme();
  const router = useRouter();
  const qc = useQueryClient();
  const me = useMe();
  const reveal = useQuery({
    queryKey: ['reveal', id], queryFn: () => api.reveal(id),
    retry: (n, e) => e instanceof ApiError && e.code === 'NOT_RATED_YET' && n < 20, retryDelay: 2000,
  });
  const rating = useQuery({ queryKey: qk.rating(me.data?.playerId ?? ''), queryFn: () => api.rating(me.data!.playerId), enabled: !!me.data && !!reveal.data });
  const anim = useRef(new Animated.Value(0)).current;
  const [shown, setShown] = useState<number | null>(null);

  useEffect(() => {
    if (!reveal.data) return;
    const { ratingBefore: a, ratingAfter: b } = reveal.data;
    qc.invalidateQueries({ queryKey: qk.rating(me.data?.playerId ?? '') });
    qc.invalidateQueries({ queryKey: qk.history(me.data?.playerId ?? '') });
    qc.invalidateQueries({ queryKey: qk.myGames });
    const sub = anim.addListener(({ value }) => setShown(a + (b - a) * value));
    Animated.timing(anim, { toValue: 1, duration: 1800, useNativeDriver: false }).start();
    return () => anim.removeListener(sub);
  }, [reveal.data, anim, qc, me.data?.playerId]);

  if (!reveal.data) return reveal.isError ? <Screen><P>Ratings for this session aren't ready yet. Pull to refresh in a moment.</P></Screen> : <Loading />;
  const r = reveal.data;
  const delta = r.ratingAfter - r.ratingBefore;
  const after = bandOf(r.ratingAfter);
  const official = rating.data;
  const aboveBand = official ? after.min > (bandByCode(official.band).min) : false;
  const maxAbs = Math.max(10, ...r.games.map((g) => Math.abs(g.delta)));

  return (
    <Screen>
      <Card tone="band" style={{ alignItems: 'center', paddingVertical: 28 }}>
        <Text style={{ color: t.skyInk, fontSize: 16 }}>{Math.round(r.ratingBefore)} →</Text>
        <Text accessibilityLabel={`New rating ${Math.round(r.ratingAfter)}`} style={{ fontSize: 72, fontWeight: '800', color: t.skyInk, letterSpacing: -2, fontVariant: ['tabular-nums'] }}>{Math.round(shown ?? r.ratingBefore)}</Text>
        <Text style={{ fontSize: 26, fontWeight: '800', color: delta >= 0 ? t.win : t.loss }}>{signed(delta)}</Text>
        <Row style={{ justifyContent: 'center', marginTop: 6 }}>
          {official ? <Tag label={`Band ${official.band === 'OPEN' ? 'Open' : official.band} · ${official.bandLabel}`} /> : null}
          {aboveBand ? <Tag label={`Playing at ${after.code} level`} tone="accent" /> : null}
          {r.capped ? <Tag label="Capped at 60" /> : null}
          {pointsToNextBand(r.ratingAfter) ? <Tag label={`${pointsToNextBand(r.ratingAfter)} to next band`} /> : null}
        </Row>
      </Card>

      {aboveBand ? <P muted small>Finish your next session above {Math.round(after.min)} as well and you move up to {after.label}, with a 30-day floor.</P> : null}
      <H2>Game by game</H2>
      {[...r.games].sort((a, b) => a.round - b.round).map((g) => {
        const w = (Math.abs(g.delta) / maxAbs) * 50;
        return (
          <Row key={g.gameId} style={{ flexWrap: 'nowrap' }}>
            <Text style={{ width: 70, color: t.muted }}>Round {g.round}</Text>
            <View style={{ flex: 1, height: 12, backgroundColor: t.line, borderRadius: 4 }}>
              <View style={{ position: 'absolute', top: 0, bottom: 0, width: `${w}%`, backgroundColor: g.delta >= 0 ? t.win : t.loss, borderRadius: 4, ...(g.delta >= 0 ? { left: '50%' } : { right: '50%' }) }} />
            </View>
            <Text style={{ width: 54, textAlign: 'right', fontWeight: '700', color: g.delta >= 0 ? t.win : t.loss }}>{g.delta >= 0 ? '+' : ''}{g.delta.toFixed(1)}</Text>
          </Row>
        );
      })}
      <P muted small>Each bar compares your expected chance of winning with the result, weighted by the score margin. A close loss to a stronger pair costs very little.</P>
      <Row>
        <Button title="Book next week" onPress={() => router.replace('/')} />
        <Button title="My profile" kind="secondary" onPress={() => router.replace('/profile')} />
      </Row>
    </Screen>
  );
}
