import { useEffect, useMemo, useState } from 'react';
import { AppState } from 'react-native';

import { FOOD_BY_ID } from '../data/foods';
import { dayKey, type DayKey } from '../lib/date';
import {
  BADGES,
  computeStats,
  computeStreak,
  computeXp,
  earnedBadgeIds,
  levelFor,
  type LevelInfo,
  type Stats,
  type StreakInfo,
} from '../lib/gamification';
import { computeTargets, goalProgress, type GoalProgress, type Targets } from '../lib/nutrition';
import { summarizeDay, summarizeRange, type DaySummary } from '../lib/summary';
import { useStore } from '../store';

/** Today's key, refreshed when the app returns to the foreground or the day rolls over. */
export function useToday(): DayKey {
  const [today, setToday] = useState(dayKey());
  useEffect(() => {
    const tick = () => setToday((prev) => (prev === dayKey() ? prev : dayKey()));
    const sub = AppState.addEventListener('change', (s) => s === 'active' && tick());
    const id = setInterval(tick, 60_000);
    return () => {
      sub.remove();
      clearInterval(id);
    };
  }, []);
  return today;
}

export function useTargets(): Targets {
  const profile = useStore((s) => s.profile);
  const goal = useStore((s) => s.goal);
  const water = useStore((s) => s.waterGoalMl);
  return useMemo(() => computeTargets(profile, goal, water ?? undefined), [profile, goal, water]);
}

export function useDaySummary(day: DayKey): DaySummary {
  const targets = useTargets();
  const log = useStore((s) => s.days[day]);
  const eatBack = useStore((s) => s.eatBackPct);
  return useMemo(() => summarizeDay(day, log, targets, eatBack), [day, log, targets, eatBack]);
}

export interface Gamification {
  summaries: DaySummary[];
  byDay: Record<DayKey, DaySummary>;
  streak: StreakInfo;
  stats: Stats;
  earned: string[];
  level: LevelInfo;
  goal: GoalProgress | null;
}

export function useGamification(): Gamification {
  const today = useToday();
  const targets = useTargets();
  const days = useStore((s) => s.days);
  const eatBack = useStore((s) => s.eatBackPct);
  const weights = useStore((s) => s.weights);
  const goal = useStore((s) => s.goal);
  const goalHistory = useStore((s) => s.goalHistory);
  const health = useStore((s) => s.health);
  const reminders = useStore((s) => s.reminders);
  const profile = useStore((s) => s.profile);

  return useMemo(() => {
    const summaries = summarizeRange(days, targets, today, eatBack);
    const byDay = Object.fromEntries(summaries.map((s) => [s.day, s]));
    const logged = new Set(summaries.filter((s) => s.logged).map((s) => s.day));
    const streak = computeStreak(logged, today);
    const first = weights[0]?.kg ?? profile.weightKg;
    const kgLost = Math.max(0, first - profile.weightKg);
    const stats = computeStats(summaries, streak, {
      kgLost,
      goalsAchieved: goalHistory.filter((g) => g.achieved).length,
      healthConnected: health.connected,
      remindersOn: reminders.water.enabled || reminders.meals.enabled || reminders.streak.enabled,
      categoryOf: (id) => FOOD_BY_ID[id]?.category,
    });
    const earned = earnedBadgeIds(stats);
    const level = levelFor(computeXp(summaries, earned.length));
    return {
      summaries,
      byDay,
      streak,
      stats,
      earned,
      level,
      goal: goal ? goalProgress(goal, profile.weightKg, today) : null,
    };
  }, [days, targets, today, eatBack, weights, goal, goalHistory, health.connected, reminders, profile.weightKg]);
}

export const BADGE_BY_ID = Object.fromEntries(BADGES.map((b) => [b.id, b]));
