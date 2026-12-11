import AsyncStorage from '@react-native-async-storage/async-storage';
import type { KV } from '@/mock/DemoApi';

export const asyncKv: KV = {
  get: (k) => AsyncStorage.getItem(k),
  set: (k, v) => AsyncStorage.setItem(k, v),
};
