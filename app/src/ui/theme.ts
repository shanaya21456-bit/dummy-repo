import { useColorScheme } from 'react-native';

const light = { bg: '#ffffff', card: '#f3f8fc', line: '#dce7f0', ink: '#10223a', muted: '#5a6b80', sky: '#4fb3e8', skyInk: '#0b2540', accent: '#ff7a1a', onAccent: '#ffffff', win: '#0f8a4e', loss: '#c4362b', band: '#4fb3e8' };
const dark: typeof light = { bg: '#0b1726', card: '#122238', line: '#1f3350', ink: '#e8f1fa', muted: '#93a6bb', sky: '#4fb3e8', skyInk: '#e8f1fa', accent: '#ff7a1a', onAccent: '#ffffff', win: '#4fd18f', loss: '#ff8a7d', band: '#123a5a' };

export type Palette = typeof light;
export const useTheme = (): Palette => (useColorScheme() === 'dark' ? dark : light);
export const font = { title: 'System', body: 'System' };
