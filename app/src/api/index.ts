import type { Api } from './Api';
import { HttpApi } from './HttpApi';
import { DemoApi } from '@/mock/DemoApi';
import { asyncKv } from './storage';

let token: string | null = null;
export const setApiToken = (t: string | null) => { token = t; };

/**
 * EXPO_PUBLIC_API_URL set → the Spring Boot backend. Unset → the in-app demo backend,
 * so the app is fully usable before the server is deployed.
 */
const baseUrl = process.env.EXPO_PUBLIC_API_URL;
export const api: Api = baseUrl ? new HttpApi(baseUrl.replace(/\/$/, ''), () => token) : new DemoApi(asyncKv);

export * from './Api';
export type * from './types';
