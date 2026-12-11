import React from 'react';
import { Tabs } from 'expo-router';
import { Ionicons } from '@expo/vector-icons';
import { useTheme } from '@/ui/theme';

export default function TabsLayout() {
  const t = useTheme();
  const icon = (name: React.ComponentProps<typeof Ionicons>['name']) => ({ color, size }: { color: unknown; size: number }) => <Ionicons name={name} color={String(color)} size={size} />;
  return (
    <Tabs screenOptions={{ tabBarActiveTintColor: t.accent, tabBarInactiveTintColor: t.muted, tabBarStyle: { backgroundColor: t.bg, borderTopColor: t.line },
      headerStyle: { backgroundColor: t.bg }, headerTintColor: t.ink, headerShadowVisible: false, sceneStyle: { backgroundColor: t.bg } }}>
      <Tabs.Screen name="index" options={{ title: 'Play', tabBarIcon: icon('tennisball-outline') }} />
      <Tabs.Screen name="games" options={{ title: 'My games', tabBarIcon: icon('calendar-outline') }} />
      <Tabs.Screen name="clubs" options={{ title: 'Clubs', tabBarIcon: icon('people-outline') }} />
      <Tabs.Screen name="profile" options={{ title: 'Profile', tabBarIcon: icon('person-circle-outline') }} />
    </Tabs>
  );
}
