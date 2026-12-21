/**
 * Local reminders (no server, free). Phone notifications are mirrored to paired watches
 * automatically: Apple Watch, Galaxy Watch / Wear OS, Huawei, Xiaomi, Amazfit… show them and
 * the "+250 ml" button works from the wrist.
 */
import * as Notifications from 'expo-notifications';
import { AndroidImportance } from 'expo-notifications';
import * as TaskManager from 'expo-task-manager';
import AsyncStorage from '@react-native-async-storage/async-storage';
import { Platform } from 'react-native';

import { computeStreak } from '../lib/gamification';
import { dayKey } from '../lib/date';
import { planNotifications } from '../lib/notificationPlan';
import { computeTargets } from '../lib/nutrition';
import type { MealType } from '../lib/types';
import { useStore } from '../store';
import { logWater, onDataChanged } from './actions';

export const WATER_CATEGORY = 'water';
export const ACTION_WATER = 'add-water';
export const ACTION_WATER_BIG = 'add-water-big';
const TASK = 'denge-notification-actions';
const HANDLED_KEY = 'denge.handledResponses';

const isWeb = Platform.OS === 'web';

if (!isWeb) {
  Notifications.setNotificationHandler({
    handleNotification: async () => ({
      shouldShowBanner: true,
      shouldShowList: true,
      shouldPlaySound: false,
      shouldSetBadge: false,
    }),
  });

  // Runs even when the app is closed (Android) so "+250 ml" from a watch is counted.
  TaskManager.defineTask(TASK, async ({ data }) => {
    const resp = data as unknown as Notifications.NotificationResponse | undefined;
    if (resp?.actionIdentifier) await handleResponse(resp);
  });
}

async function alreadyHandled(id: string): Promise<boolean> {
  const raw = (await AsyncStorage.getItem(HANDLED_KEY)) ?? '[]';
  const list: string[] = JSON.parse(raw);
  if (list.includes(id)) return true;
  await AsyncStorage.setItem(HANDLED_KEY, JSON.stringify([id, ...list].slice(0, 50)));
  return false;
}

export async function handleResponse(resp: Notifications.NotificationResponse): Promise<string | null> {
  const action = resp.actionIdentifier;
  if (action !== ACTION_WATER && action !== ACTION_WATER_BIG) {
    const d = resp.notification.request.content.data as Record<string, string> | undefined;
    if (d?.kind === 'meal' && d.meal) return `/add-food?meal=${d.meal}`;
    return null;
  }
  const key = `${resp.notification.request.identifier}:${action}:${resp.notification.date}`;
  if (await alreadyHandled(key)) return null;
  if (!useStore.persist.hasHydrated()) await useStore.persist.rehydrate();
  logWater(action === ACTION_WATER_BIG ? 500 : useStore.getState().waterQuickMl || 250);
  return null;
}

export async function setupNotifications(): Promise<void> {
  if (isWeb) return;
  if (Platform.OS === 'android') {
    await Notifications.setNotificationChannelAsync('reminders', {
      name: 'Hatırlatmalar',
      importance: AndroidImportance.HIGH,
      vibrationPattern: [0, 200, 100, 200],
    });
  }
  await Notifications.setNotificationCategoryAsync(WATER_CATEGORY, [
    { identifier: ACTION_WATER, buttonTitle: '💧 +250 ml', options: { opensAppToForeground: false } },
    { identifier: ACTION_WATER_BIG, buttonTitle: '💧 +500 ml', options: { opensAppToForeground: false } },
  ]);
  await Notifications.registerTaskAsync(TASK).catch(() => {});
  onDataChanged(() => {
    void rescheduleReminders();
  });
}

export async function requestNotificationPermission(): Promise<boolean> {
  if (isWeb) return false;
  const cur = await Notifications.getPermissionsAsync();
  if (cur.granted) return true;
  const res = await Notifications.requestPermissionsAsync();
  return res.granted;
}

let pending: ReturnType<typeof setTimeout> | null = null;

/** Rebuilds the next few days of reminders from the current data. Debounced. */
export function rescheduleReminders(): Promise<void> {
  if (isWeb) return Promise.resolve();
  if (pending) clearTimeout(pending);
  return new Promise((resolve) => {
    pending = setTimeout(() => {
      pending = null;
      doReschedule().finally(resolve);
    }, 400);
  });
}

async function doReschedule() {
  const perm = await Notifications.getPermissionsAsync();
  await Notifications.cancelAllScheduledNotificationsAsync();
  if (!perm.granted) return;
  const s = useStore.getState();
  if (!s.onboarded) return;
  const today = dayKey();
  const log = s.days[today];
  const targets = computeTargets(s.profile, s.goal, s.waterGoalMl ?? undefined);
  const logged = new Set(Object.entries(s.days).filter(([, d]) => d.foods.length > 0).map(([k]) => k));
  const planned = planNotifications(s.reminders, {
    now: new Date(),
    todayWaterMl: (log?.water ?? []).reduce((a, w) => a + w.ml, 0),
    waterGoalMl: targets.waterMl,
    todayLogged: (log?.foods.length ?? 0) > 0,
    mealsLoggedToday: [...new Set((log?.foods ?? []).map((f) => f.meal))] as MealType[],
    streak: computeStreak(logged, today).current,
    name: s.profile.name,
  });
  for (const n of planned) {
    await Notifications.scheduleNotificationAsync({
      identifier: n.id,
      content: {
        title: n.title,
        body: n.body,
        data: n.data,
        categoryIdentifier: n.category === 'water' ? WATER_CATEGORY : undefined,
        sound: false,
      },
      trigger: { type: Notifications.SchedulableTriggerInputTypes.DATE, date: n.date, channelId: 'reminders' },
    });
  }
}
