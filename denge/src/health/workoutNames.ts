import { findActivity } from '../lib/activities';

type Named = { name: string; emoji: string };

const fromActivity = (id: string): Named => {
  const a = findActivity(id);
  return a ? { name: a.name, emoji: a.emoji } : { name: 'Antrenman', emoji: '💪' };
};

/** Apple HKWorkoutActivityType raw values → name. */
const HK: Record<number, string> = {
  4: 'badminton', 6: 'basketball', 8: 'boxing', 13: 'cycling', 14: 'dance', 20: 'fitness', 24: 'hiking',
  28: 'martial', 37: 'running', 41: 'football', 44: 'stairs', 46: 'swimming', 47: 'tabletennis', 48: 'tennis',
  50: 'fitness', 51: 'volleyball', 52: 'walking', 57: 'yoga', 61: 'skiing', 63: 'hiit', 64: 'jumprope',
  65: 'boxing', 66: 'pilates', 68: 'stairs', 77: 'dance', 79: 'gardening',
};

/** Health Connect ExerciseType values → name. */
const HC: Record<number, string> = {
  5: 'basketball', 8: 'biking', 9: 'cycling', 11: 'boxing', 16: 'dance', 37: 'hiking', 36: 'hiit', 48: 'pilates',
  56: 'running', 57: 'running', 64: 'football', 70: 'fitness', 73: 'swimming', 74: 'swimming', 75: 'tabletennis',
  76: 'tennis', 78: 'volleyball', 79: 'walking', 83: 'yoga', 2: 'badminton', 61: 'skiing', 68: 'stairs', 69: 'stairs',
};

export function appleWorkoutName(type: number): Named {
  return fromActivity(HK[type] === 'biking' ? 'cycling' : HK[type] ?? '');
}

export function healthConnectWorkoutName(type: number, title?: string): Named {
  const id = HC[type] === 'biking' ? 'cycling' : HC[type];
  const n = fromActivity(id ?? '');
  return title && !id ? { ...n, name: title } : n;
}
