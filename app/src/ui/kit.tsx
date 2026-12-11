import React from 'react';
import { ActivityIndicator, Pressable, ScrollView, StyleProp, StyleSheet, Text, TextInput, TextInputProps, TextStyle, View, ViewStyle, RefreshControl } from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';
import Svg, { Polyline } from 'react-native-svg';
import { useTheme } from './theme';
import { ApiError } from '@/api/Api';

export function Screen({ children, refreshing, onRefresh, padded = true }: { children: React.ReactNode; refreshing?: boolean; onRefresh?: () => void; padded?: boolean }) {
  const t = useTheme();
  return (
    <SafeAreaView edges={['left', 'right']} style={{ flex: 1, backgroundColor: t.bg }}>
      <ScrollView contentContainerStyle={{ padding: padded ? 16 : 0, paddingBottom: 48, gap: 14, maxWidth: 760, width: '100%', alignSelf: 'center' }}
        refreshControl={onRefresh ? <RefreshControl refreshing={!!refreshing} onRefresh={onRefresh} /> : undefined}>
        {children}
      </ScrollView>
    </SafeAreaView>
  );
}

export function H1({ children, style }: { children: React.ReactNode; style?: StyleProp<TextStyle> }) {
  const t = useTheme();
  return <Text accessibilityRole="header" style={[{ fontSize: 30, fontWeight: '700', color: t.ink, letterSpacing: -0.5 }, style]}>{children}</Text>;
}
export function H2({ children, style }: { children: React.ReactNode; style?: StyleProp<TextStyle> }) {
  const t = useTheme();
  return <Text accessibilityRole="header" style={[{ fontSize: 20, fontWeight: '700', color: t.ink }, style]}>{children}</Text>;
}
export function P({ children, muted, small, style }: { children: React.ReactNode; muted?: boolean; small?: boolean; style?: StyleProp<TextStyle> }) {
  const t = useTheme();
  return <Text style={[{ fontSize: small ? 13 : 16, lineHeight: small ? 18 : 23, color: muted ? t.muted : t.ink }, style]}>{children}</Text>;
}

export function Card({ children, style, tone = 'card' }: { children: React.ReactNode; style?: StyleProp<ViewStyle>; tone?: 'card' | 'band' }) {
  const t = useTheme();
  return <View style={[{ backgroundColor: tone === 'band' ? t.band : t.card, borderRadius: 16, padding: 16, gap: 8 }, style]}>{children}</View>;
}

export function Button({ title, onPress, kind = 'primary', loading, disabled, style, accessibilityLabel }: {
  title: string; onPress: () => void; kind?: 'primary' | 'secondary' | 'ghost' | 'danger'; loading?: boolean; disabled?: boolean; style?: StyleProp<ViewStyle>; accessibilityLabel?: string;
}) {
  const t = useTheme();
  const bg = kind === 'primary' ? t.accent : kind === 'danger' ? t.loss : 'transparent';
  const fg = kind === 'primary' || kind === 'danger' ? t.onAccent : t.ink;
  return (
    <Pressable accessibilityRole="button" accessibilityLabel={accessibilityLabel ?? title} disabled={disabled || loading} onPress={onPress}
      style={({ pressed }) => [{ minHeight: 48, paddingHorizontal: 18, borderRadius: 12, alignItems: 'center', justifyContent: 'center', backgroundColor: bg,
        borderWidth: kind === 'secondary' ? 1.5 : 0, borderColor: t.line, opacity: disabled ? 0.45 : pressed ? 0.8 : 1 }, style]}>
      {loading ? <ActivityIndicator color={fg} /> : <Text style={{ color: fg, fontSize: 16, fontWeight: '600' }}>{title}</Text>}
    </Pressable>
  );
}

export function Tag({ label, tone = 'plain' }: { label: string; tone?: 'plain' | 'accent' | 'win' | 'loss' }) {
  const t = useTheme();
  const bg = tone === 'accent' ? t.accent : tone === 'win' ? t.win : tone === 'loss' ? t.loss : t.line;
  return <View style={{ backgroundColor: bg, borderRadius: 99, paddingHorizontal: 10, paddingVertical: 3, alignSelf: 'flex-start' }}>
    <Text style={{ fontSize: 13, fontWeight: '500', color: tone === 'plain' ? t.ink : '#fff' }}>{label}</Text></View>;
}

export function Chip({ label, selected, onPress }: { label: string; selected: boolean; onPress: () => void }) {
  const t = useTheme();
  return <Pressable accessibilityRole="button" accessibilityState={{ selected }} onPress={onPress}
    style={{ minHeight: 40, paddingHorizontal: 14, borderRadius: 99, justifyContent: 'center', backgroundColor: selected ? t.ink : 'transparent', borderWidth: 1.5, borderColor: selected ? t.ink : t.line }}>
    <Text style={{ color: selected ? t.bg : t.ink, fontWeight: '500' }}>{label}</Text></Pressable>;
}

export function Field({ label, error, ...props }: TextInputProps & { label: string; error?: string | null }) {
  const t = useTheme();
  return (
    <View style={{ gap: 6 }}>
      <Text style={{ color: t.ink, fontWeight: '600', fontSize: 14 }}>{label}</Text>
      <TextInput placeholderTextColor={t.muted} {...props}
        style={[{ minHeight: 48, borderRadius: 12, borderWidth: 1.5, borderColor: error ? t.loss : t.line, paddingHorizontal: 14, fontSize: 16, color: t.ink, backgroundColor: t.bg }, props.style]} />
      {error ? <Text style={{ color: t.loss, fontSize: 13 }}>{error}</Text> : null}
    </View>
  );
}

export function ConfidenceBar({ percent }: { percent: number }) {
  const t = useTheme();
  return <View accessibilityLabel={`Confidence ${percent}%`} style={{ height: 6, borderRadius: 3, backgroundColor: t.line, width: 140 }}>
    <View style={{ width: `${percent}%`, height: '100%', borderRadius: 3, backgroundColor: t.sky }} /></View>;
}

export function Sparkline({ values, width = 140, height = 36 }: { values: number[]; width?: number; height?: number }) {
  const t = useTheme();
  if (values.length < 2) return null;
  const mn = Math.min(...values) - 5, mx = Math.max(...values) + 5;
  const pts = values.map((v, i) => `${(i / (values.length - 1)) * width},${height - ((v - mn) / (mx - mn)) * height}`).join(' ');
  return <Svg width={width} height={height}><Polyline points={pts} fill="none" stroke={t.sky} strokeWidth={2.5} /></Svg>;
}

export function Row({ children, style }: { children: React.ReactNode; style?: StyleProp<ViewStyle> }) {
  return <View style={[{ flexDirection: 'row', alignItems: 'center', gap: 10, flexWrap: 'wrap' }, style]}>{children}</View>;
}

export function Divider() {
  const t = useTheme();
  return <View style={{ height: StyleSheet.hairlineWidth, backgroundColor: t.line }} />;
}

export function Loading() {
  const t = useTheme();
  return <View style={{ flex: 1, alignItems: 'center', justifyContent: 'center', padding: 40, backgroundColor: t.bg }}><ActivityIndicator color={t.accent} /></View>;
}

export function ErrorNote({ error }: { error: unknown }) {
  const t = useTheme();
  if (!error) return null;
  const msg = error instanceof ApiError ? error.message : "Couldn't reach Rated Play. Check your connection and try again.";
  return <Text accessibilityLiveRegion="polite" style={{ color: t.loss, fontSize: 14 }}>{msg}</Text>;
}

export function Empty({ title, body, action }: { title: string; body: string; action?: React.ReactNode }) {
  return <Card style={{ alignItems: 'flex-start' }}><H2>{title}</H2><P muted>{body}</P>{action}</Card>;
}
