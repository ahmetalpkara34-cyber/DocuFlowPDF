import * as Notifications from 'expo-notifications';
import { router, Stack, ThemeProvider, DarkTheme, DefaultTheme } from 'expo-router';
import * as SplashScreen from 'expo-splash-screen';
import { StatusBar } from 'expo-status-bar';
import { useEffect } from 'react';
import { AppState, Platform } from 'react-native';
import { GestureHandlerRootView } from 'react-native-gesture-handler';

import { Celebration } from '../components/Celebration';
import { handleResponse, rescheduleReminders, setupNotifications } from '../services/notifications';
import { syncHealth } from '../services/sync';
import { useStore } from '../store';
import { useColors } from '../theme';

SplashScreen.preventAutoHideAsync().catch(() => {});

export default function RootLayout() {
  const hydrated = useStore((s) => s.hydrated);
  const c = useColors();

  useEffect(() => {
    if (!hydrated) return;
    SplashScreen.hideAsync().catch(() => {});
    if (Platform.OS === 'web') return;

    setupNotifications()
      .then(() => rescheduleReminders())
      .catch(() => {});
    void syncHealth();

    const open = (r: Notifications.NotificationResponse | null) => {
      if (!r) return;
      handleResponse(r)
        .then((url) => url && router.push(url as never))
        .catch(() => {});
    };
    Notifications.getLastNotificationResponseAsync().then(open).catch(() => {});
    const sub = Notifications.addNotificationResponseReceivedListener(open);
    const app = AppState.addEventListener('change', (st) => {
      if (st === 'active') {
        void syncHealth();
        void rescheduleReminders();
      }
    });
    const interval = setInterval(() => AppState.currentState === 'active' && syncHealth(), 5 * 60_000);
    return () => {
      sub.remove();
      app.remove();
      clearInterval(interval);
    };
  }, [hydrated]);

  if (!hydrated) return null;

  const base = c.dark ? DarkTheme : DefaultTheme;
  const navTheme = {
    ...base,
    colors: { ...base.colors, primary: c.primary, background: c.bg, card: c.card, text: c.text, border: c.border },
  };

  return (
    <GestureHandlerRootView style={{ flex: 1 }}>
      <ThemeProvider value={navTheme}>
        <StatusBar style={c.dark ? 'light' : 'dark'} />
        <Stack
          screenOptions={{
            headerStyle: { backgroundColor: c.bg },
            headerTintColor: c.text,
            headerShadowVisible: false,
            headerBackTitle: 'Geri',
            contentStyle: { backgroundColor: c.bg },
          }}
        >
          <Stack.Screen name="index" options={{ headerShown: false }} />
          <Stack.Screen name="onboarding" options={{ headerShown: false, gestureEnabled: false }} />
          <Stack.Screen name="(tabs)" options={{ headerShown: false }} />
          <Stack.Screen name="photo" options={{ presentation: 'modal' }} />
          <Stack.Screen name="barcode" options={{ presentation: 'modal' }} />
          <Stack.Screen name="avatar" options={{ presentation: 'modal' }} />
          <Stack.Screen name="goals" options={{ presentation: 'modal' }} />
        </Stack>
        <Celebration />
      </ThemeProvider>
    </GestureHandlerRootView>
  );
}
