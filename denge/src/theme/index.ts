import { useColorScheme } from 'react-native';

import { themeById } from '../lib/gamification';
import { useStore } from '../store';

export interface Colors {
  dark: boolean;
  primary: string;
  primarySoft: string;
  accent: string;
  bg: string;
  card: string;
  cardAlt: string;
  text: string;
  textDim: string;
  border: string;
  danger: string;
  warning: string;
  success: string;
  water: string;
  protein: string;
  carbs: string;
  fat: string;
  burn: string;
  onPrimary: string;
}

/** Mixes a hex colour with white (amount > 0) or black (amount < 0). */
export function tint(hex: string, amount: number): string {
  const n = parseInt(hex.slice(1), 16);
  const ch = [(n >> 16) & 255, (n >> 8) & 255, n & 255].map((c) =>
    Math.round(amount >= 0 ? c + (255 - c) * amount : c * (1 + amount)),
  );
  return `#${ch.map((c) => c.toString(16).padStart(2, '0')).join('')}`;
}

export function alpha(hex: string, a: number): string {
  return `${hex}${Math.round(a * 255)
    .toString(16)
    .padStart(2, '0')}`;
}

export function makeColors(themeId: string, dark: boolean): Colors {
  const t = themeById(themeId);
  return dark
    ? {
        dark,
        primary: tint(t.primary, 0.25),
        primarySoft: alpha(tint(t.primary, 0.25), 0.18),
        accent: tint(t.accent, 0.15),
        bg: '#0E1113',
        card: '#181C1F',
        cardAlt: '#22272B',
        text: '#F2F4F5',
        textDim: '#9AA4AB',
        border: '#2A3035',
        danger: '#F87171',
        warning: '#FBBF24',
        success: '#4ADE80',
        water: '#38BDF8',
        protein: '#F472B6',
        carbs: '#FBBF24',
        fat: '#A78BFA',
        burn: '#FB923C',
        onPrimary: '#0E1113',
      }
    : {
        dark,
        primary: t.primary,
        primarySoft: alpha(t.primary, 0.12),
        accent: t.accent,
        bg: '#F5F7F6',
        card: '#FFFFFF',
        cardAlt: '#EEF2F0',
        text: '#14191C',
        textDim: '#5E6A71',
        border: '#E1E6E3',
        danger: '#DC2626',
        warning: '#D97706',
        success: '#16A34A',
        water: '#0EA5E9',
        protein: '#DB2777',
        carbs: '#D97706',
        fat: '#7C3AED',
        burn: '#EA580C',
        onPrimary: '#FFFFFF',
      };
}

export function useColors(): Colors {
  const scheme = useColorScheme();
  const themeId = useStore((s) => s.themeId);
  const mode = useStore((s) => s.colorMode);
  const dark = mode === 'system' ? scheme === 'dark' : mode === 'dark';
  return makeColors(themeId, dark);
}
