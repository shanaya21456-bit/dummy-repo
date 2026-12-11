import { Platform } from 'react-native';
import * as Device from 'expo-device';
import * as Notifications from 'expo-notifications';
import Constants from 'expo-constants';
import type { Api } from '@/api/Api';

Notifications.setNotificationHandler({
  handleNotification: async () => ({ shouldShowBanner: true, shouldShowList: true, shouldPlaySound: true, shouldSetBadge: false }),
});

/**
 * Registers this device for Expo push. The backend's notification worker sends booking confirmations,
 * reminders, waitlist offers, "session in your band opened" and rating-ready pushes to this token.
 * Never throws: push is best-effort and must not block sign-in.
 */
export async function registerForPush(api: Api): Promise<void> {
  try {
    if (Platform.OS === 'web' || !Device.isDevice || api.kind === 'demo') return;
    if (Platform.OS === 'android') {
      await Notifications.setNotificationChannelAsync('default', { name: 'Sessions', importance: Notifications.AndroidImportance.HIGH });
    }
    const current = await Notifications.getPermissionsAsync();
    const granted = current.granted || (await Notifications.requestPermissionsAsync()).granted;
    if (!granted) return;
    const projectId = Constants.expoConfig?.extra?.eas?.projectId as string | undefined;
    const { data } = await Notifications.getExpoPushTokenAsync(projectId ? { projectId } : undefined);
    await api.registerPushToken(data, Platform.OS);
  } catch {
    // ignored by design
  }
}
