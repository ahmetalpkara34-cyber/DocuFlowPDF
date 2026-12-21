import Ionicons from '@expo/vector-icons/Ionicons';
import { Tabs } from 'expo-router/js-tabs';

import { useColors } from '../../theme';

function icon(name: React.ComponentProps<typeof Ionicons>['name']) {
  function TabIcon({ color, size }: { color: unknown; size: number }) {
    return <Ionicons name={name} color={color as string} size={size} />;
  }
  return TabIcon;
}

export default function TabsLayout() {
  const c = useColors();
  return (
    <Tabs
      screenOptions={{
        headerShown: false,
        tabBarActiveTintColor: c.primary,
        tabBarInactiveTintColor: c.textDim,
        tabBarStyle: { backgroundColor: c.card, borderTopColor: c.border },
        tabBarLabelStyle: { fontWeight: '600' },
      }}
    >
      <Tabs.Screen name="index" options={{ title: 'Bugün', tabBarIcon: icon('today') }} />
      <Tabs.Screen name="plan" options={{ title: 'Plan', tabBarIcon: icon('restaurant') }} />
      <Tabs.Screen name="progress" options={{ title: 'İlerleme', tabBarIcon: icon('trending-down') }} />
      <Tabs.Screen name="rewards" options={{ title: 'Ödüller', tabBarIcon: icon('trophy') }} />
      <Tabs.Screen name="profile" options={{ title: 'Profil', tabBarIcon: icon('person-circle') }} />
    </Tabs>
  );
}
