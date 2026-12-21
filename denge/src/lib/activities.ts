/**
 * Manual activities. MET values follow the Adult Compendium of Physical Activities
 * (light / moderate / vigorous variants). Calories are NET: (MET - 1) × kg × hours,
 * because resting energy is already part of the daily baseline.
 */

export type Intensity = 'light' | 'moderate' | 'vigorous';

export interface ActivityType {
  id: string;
  name: string;
  emoji: string;
  met: Record<Intensity, number>;
}

export const ACTIVITIES: ActivityType[] = [
  { id: 'walking', name: 'Yürüyüş', emoji: '🚶', met: { light: 2.8, moderate: 3.5, vigorous: 5.0 } },
  { id: 'running', name: 'Koşu', emoji: '🏃', met: { light: 7.0, moderate: 9.8, vigorous: 11.8 } },
  { id: 'basketball', name: 'Basketbol', emoji: '🏀', met: { light: 4.5, moderate: 6.5, vigorous: 8.0 } },
  { id: 'swimming', name: 'Yüzme', emoji: '🏊', met: { light: 5.0, moderate: 6.0, vigorous: 9.8 } },
  { id: 'football', name: 'Futbol', emoji: '⚽', met: { light: 5.0, moderate: 7.0, vigorous: 10.0 } },
  { id: 'cycling', name: 'Bisiklet', emoji: '🚴', met: { light: 4.0, moderate: 6.8, vigorous: 10.0 } },
  { id: 'volleyball', name: 'Voleybol', emoji: '🏐', met: { light: 3.0, moderate: 4.0, vigorous: 6.0 } },
  { id: 'tennis', name: 'Tenis', emoji: '🎾', met: { light: 5.0, moderate: 7.3, vigorous: 8.0 } },
  { id: 'fitness', name: 'Ağırlık / Fitness', emoji: '🏋️', met: { light: 3.5, moderate: 5.0, vigorous: 6.0 } },
  { id: 'yoga', name: 'Yoga', emoji: '🧘', met: { light: 2.3, moderate: 3.0, vigorous: 4.0 } },
  { id: 'pilates', name: 'Pilates', emoji: '🤸', met: { light: 2.8, moderate: 3.0, vigorous: 3.8 } },
  { id: 'dance', name: 'Dans', emoji: '💃', met: { light: 3.5, moderate: 5.0, vigorous: 7.3 } },
  { id: 'hiking', name: 'Doğa yürüyüşü', emoji: '🥾', met: { light: 4.5, moderate: 6.0, vigorous: 7.8 } },
  { id: 'stairs', name: 'Merdiven çıkma', emoji: '🪜', met: { light: 4.0, moderate: 6.0, vigorous: 8.8 } },
  { id: 'jumprope', name: 'İp atlama', emoji: '🪢', met: { light: 8.8, moderate: 11.0, vigorous: 12.3 } },
  { id: 'boxing', name: 'Boks', emoji: '🥊', met: { light: 5.5, moderate: 7.8, vigorous: 12.8 } },
  { id: 'martial', name: 'Dövüş sporları', emoji: '🥋', met: { light: 5.3, moderate: 7.0, vigorous: 10.3 } },
  { id: 'tabletennis', name: 'Masa tenisi', emoji: '🏓', met: { light: 3.0, moderate: 4.0, vigorous: 5.0 } },
  { id: 'badminton', name: 'Badminton', emoji: '🏸', met: { light: 4.5, moderate: 5.5, vigorous: 7.0 } },
  { id: 'hiit', name: 'HIIT / Kardiyo', emoji: '🔥', met: { light: 5.0, moderate: 7.0, vigorous: 8.0 } },
  { id: 'skiing', name: 'Kayak', emoji: '⛷️', met: { light: 4.3, moderate: 5.3, vigorous: 8.0 } },
  { id: 'housework', name: 'Ev işleri', emoji: '🧹', met: { light: 2.3, moderate: 3.3, vigorous: 4.0 } },
  { id: 'gardening', name: 'Bahçe işleri', emoji: '🌱', met: { light: 2.5, moderate: 3.8, vigorous: 5.0 } },
  { id: 'playing', name: 'Çocuklarla oyun', emoji: '🧒', met: { light: 2.5, moderate: 4.0, vigorous: 5.8 } },
];

export const INTENSITY_LABEL: Record<Intensity, string> = {
  light: 'Hafif',
  moderate: 'Orta',
  vigorous: 'Yoğun',
};

export const DURATION_CHIPS = [10, 15, 20, 30, 45, 60, 90];

export function findActivity(id: string): ActivityType | undefined {
  return ACTIVITIES.find((a) => a.id === id);
}

export function activityKcal(met: number, weightKg: number, minutes: number): number {
  if (minutes <= 0 || weightKg <= 0) return 0;
  return Math.round(Math.max(0, met - 1) * weightKg * (minutes / 60));
}

export function kcalFor(activityId: string, intensity: Intensity, weightKg: number, minutes: number): number {
  const a = findActivity(activityId);
  if (!a) return 0;
  return activityKcal(a.met[intensity], weightKg, minutes);
}
