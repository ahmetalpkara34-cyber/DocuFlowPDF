import * as SecureStore from 'expo-secure-store';
import { Platform } from 'react-native';

import type { AiConfig } from '../lib/ai';

const KEY = 'denge.gemini.key';
const PROXY = 'denge.ai.proxy';

const web = {
  get: (k: string) => (typeof localStorage === 'undefined' ? null : localStorage.getItem(k)),
  set: (k: string, v: string | null) => {
    if (typeof localStorage === 'undefined') return;
    if (v) localStorage.setItem(k, v);
    else localStorage.removeItem(k);
  },
};

async function read(k: string): Promise<string | null> {
  if (Platform.OS === 'web') return web.get(k);
  return SecureStore.getItemAsync(k);
}

async function write(k: string, v: string | null): Promise<void> {
  if (Platform.OS === 'web') return web.set(k, v);
  if (v) await SecureStore.setItemAsync(k, v);
  else await SecureStore.deleteItemAsync(k);
}

/** Key typed in settings → build-time key → optional proxy. All free (Gemini free tier). */
export async function getAiConfig(): Promise<AiConfig> {
  const [userKey, proxy] = await Promise.all([read(KEY), read(PROXY)]);
  return {
    apiKey: userKey || process.env.EXPO_PUBLIC_GEMINI_API_KEY || undefined,
    proxyUrl: proxy || process.env.EXPO_PUBLIC_AI_PROXY_URL || undefined,
  };
}

export async function getSavedKey(): Promise<{ key: string | null; proxy: string | null; builtIn: boolean }> {
  const [key, proxy] = await Promise.all([read(KEY), read(PROXY)]);
  return { key, proxy, builtIn: !!(process.env.EXPO_PUBLIC_GEMINI_API_KEY || process.env.EXPO_PUBLIC_AI_PROXY_URL) };
}

export async function saveAiKey(key: string | null, proxy?: string | null): Promise<void> {
  await write(KEY, key?.trim() || null);
  if (proxy !== undefined) await write(PROXY, proxy?.trim() || null);
}
