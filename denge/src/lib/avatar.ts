/**
 * Emoji avatar builder: a face (people support 5 skin tones), a background colour,
 * an accessory and a frame. Some accessories / frames unlock with levels and badges,
 * so the profile becomes a small trophy shelf.
 */
export interface Avatar {
  face: string;
  tone: number; // 0 = default yellow, 1..5 = 🏻..🏿
  bg: string;
  accessory: string | null;
  frame: string | null;
  /** Short personal motto shown under the name. */
  motto?: string;
}

export const DEFAULT_AVATAR: Avatar = { face: '🧑', tone: 0, bg: '#BBF7D0', accessory: null, frame: null, motto: '' };

export const MOTTO_IDEAS = ['Her gün biraz daha iyi 🌱', 'Su içmeyi unutma 💧', 'Yavaş ama kararlı 🐢', 'Kendime iyi bakıyorum 💚', 'Hareket et, mutlu ol ⚡'];

export const TONES = ['', '\u{1F3FB}', '\u{1F3FC}', '\u{1F3FD}', '\u{1F3FE}', '\u{1F3FF}'];
export const TONE_SWATCH = ['#FFCC4D', '#F7DECE', '#F3D2A2', '#D5AB88', '#AF7E57', '#7C533E'];

export const PEOPLE = ['🧑', '👩', '👨', '👧', '👦', '🧔', '👱‍♀️', '👱', '👩‍🦰', '👨‍🦰', '👩‍🦱', '👨‍🦱', '👩‍🦳', '👨‍🦳', '👨‍🦲', '🧕', '👵', '👴', '🧑‍🍳', '🧑‍💻', '🧑‍🎓', '🦸', '🧙', '🧚'];
export const ANIMALS = ['🐱', '🐶', '🦊', '🐼', '🐨', '🐸', '🦁', '🐯', '🐰', '🐻', '🐵', '🦄', '🐧', '🐢', '🐙', '🌵'];

export const BACKGROUNDS = ['#BBF7D0', '#BAE6FD', '#FDE68A', '#FBCFE8', '#DDD6FE', '#FED7AA', '#FECACA', '#A7F3D0', '#E5E7EB', '#1F2937'];

export interface Unlockable {
  id: string;
  emoji: string;
  label: string;
  /** Required level, or a badge id. */
  level?: number;
  badge?: string;
}

export const ACCESSORIES: Unlockable[] = [
  { id: 'cap', emoji: '🧢', label: 'Şapka' },
  { id: 'glasses', emoji: '👓', label: 'Gözlük' },
  { id: 'flower', emoji: '🌸', label: 'Çiçek' },
  { id: 'headphones', emoji: '🎧', label: 'Kulaklık' },
  { id: 'sun', emoji: '🕶️', label: 'Güneş gözlüğü', level: 2 },
  { id: 'drop', emoji: '💧', label: 'Su damlası', badge: 'water-7' },
  { id: 'fire', emoji: '🔥', label: 'Alev', badge: 'streak-7' },
  { id: 'tophat', emoji: '🎩', label: 'Silindir', level: 4 },
  { id: 'medal', emoji: '🏅', label: 'Madalya', badge: 'streak-30' },
  { id: 'crown', emoji: '👑', label: 'Taç', level: 6 },
  { id: 'star', emoji: '🌟', label: 'Yıldız', level: 8 },
  { id: 'rainbow', emoji: '🌈', label: 'Gökkuşağı', level: 10 },
];

export const FRAMES: (Unlockable & { colors: string[] })[] = [
  { id: 'none', emoji: '⭕', label: 'Yok', colors: [] },
  { id: 'leaf', emoji: '🌿', label: 'Yaprak', colors: ['#22C55E'], level: 2 },
  { id: 'ocean', emoji: '🌊', label: 'Okyanus', colors: ['#0EA5E9'], level: 3 },
  { id: 'gold', emoji: '✨', label: 'Altın', colors: ['#F59E0B'], level: 5 },
  { id: 'fire', emoji: '🔥', label: 'Ateş', colors: ['#EF4444'], badge: 'streak-14' },
  { id: 'rainbow', emoji: '🌈', label: 'Gökkuşağı', colors: ['#EF4444', '#F59E0B', '#22C55E', '#3B82F6', '#8B5CF6'], level: 8 },
];

/** Inserts a skin-tone modifier after the first code point (works for ZWJ sequences like 👩‍🦰). */
export function applyTone(face: string, tone: number): string {
  if (!tone || !PEOPLE.includes(face)) return face;
  const [first, ...rest] = Array.from(face);
  const tail = rest.join('').replace(/^\u{FE0F}/u, '');
  return `${first}${TONES[tone]}${tail}`;
}

export function isUnlocked(u: Unlockable, level: number, earned: string[]): boolean {
  if (u.level && level < u.level) return false;
  if (u.badge && !earned.includes(u.badge)) return false;
  return true;
}

export function unlockHint(u: Unlockable): string {
  if (u.level) return `Seviye ${u.level}`;
  if (u.badge) return 'Rozetle açılır';
  return '';
}
