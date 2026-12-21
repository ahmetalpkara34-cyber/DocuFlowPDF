import Ionicons from '@expo/vector-icons/Ionicons';
import * as Haptics from 'expo-haptics';
import { Stack } from 'expo-router';
import type { ComponentProps, ReactNode } from 'react';
import {
  ActivityIndicator,
  Platform,
  Pressable,
  ScrollView,
  StyleSheet,
  Switch,
  Text,
  TextInput,
  View,
  type StyleProp,
  type TextInputProps,
  type TextStyle,
  type ViewStyle,
} from 'react-native';
import { SafeAreaView } from 'react-native-safe-area-context';

import { useColors } from '../theme';

export type IconName = ComponentProps<typeof Ionicons>['name'];

export function haptic(kind: 'light' | 'success' | 'warning' = 'light') {
  if (Platform.OS === 'web') return;
  if (kind === 'light') Haptics.impactAsync(Haptics.ImpactFeedbackStyle.Light).catch(() => {});
  else Haptics.notificationAsync(kind === 'success' ? Haptics.NotificationFeedbackType.Success : Haptics.NotificationFeedbackType.Warning).catch(() => {});
}

/** Scrollable page with safe-area padding. Set `title` for pushed (stack) screens. */
export function Screen({
  children,
  title,
  scroll = true,
  edges,
  contentStyle,
  headerRight,
}: {
  children: ReactNode;
  title?: string;
  scroll?: boolean;
  edges?: ('top' | 'bottom' | 'left' | 'right')[];
  contentStyle?: StyleProp<ViewStyle>;
  headerRight?: () => ReactNode;
}) {
  const c = useColors();
  const body = scroll ? (
    <ScrollView
      contentContainerStyle={[{ padding: 16, paddingBottom: 48, gap: 14 }, contentStyle]}
      keyboardShouldPersistTaps="handled"
    >
      {children}
    </ScrollView>
  ) : (
    <View style={[{ flex: 1, padding: 16, gap: 14 }, contentStyle]}>{children}</View>
  );
  return (
    <SafeAreaView style={{ flex: 1, backgroundColor: c.bg }} edges={edges ?? (title ? ['bottom', 'left', 'right'] : ['top', 'left', 'right'])}>
      {title ? <Stack.Screen options={{ title, headerRight }} /> : null}
      {body}
    </SafeAreaView>
  );
}

export function T({
  children,
  size = 15,
  weight = '400',
  dim,
  color,
  center,
  style,
  numberOfLines,
}: {
  children: ReactNode;
  size?: number;
  weight?: TextStyle['fontWeight'];
  dim?: boolean;
  color?: string;
  center?: boolean;
  style?: StyleProp<TextStyle>;
  numberOfLines?: number;
}) {
  const c = useColors();
  return (
    <Text
      numberOfLines={numberOfLines}
      style={[{ fontSize: size, fontWeight: weight, color: color ?? (dim ? c.textDim : c.text), textAlign: center ? 'center' : undefined }, style]}
    >
      {children}
    </Text>
  );
}

export function H({ children, style }: { children: ReactNode; style?: StyleProp<TextStyle> }) {
  return (
    <T size={18} weight="700" style={style}>
      {children}
    </T>
  );
}

export function Card({ children, style, onPress }: { children: ReactNode; style?: StyleProp<ViewStyle>; onPress?: () => void }) {
  const c = useColors();
  const base: ViewStyle = { backgroundColor: c.card, borderRadius: 18, padding: 16, gap: 10, borderWidth: StyleSheet.hairlineWidth, borderColor: c.border };
  if (onPress)
    return (
      <Pressable onPress={onPress} style={({ pressed }) => [base, { opacity: pressed ? 0.85 : 1 }, style]}>
        {children}
      </Pressable>
    );
  return <View style={[base, style]}>{children}</View>;
}

export function Row({ children, style, gap = 10 }: { children: ReactNode; style?: StyleProp<ViewStyle>; gap?: number }) {
  return <View style={[{ flexDirection: 'row', alignItems: 'center', gap }, style]}>{children}</View>;
}

export function Spacer() {
  return <View style={{ flex: 1 }} />;
}

export function Button({
  title,
  onPress,
  icon,
  variant = 'primary',
  disabled,
  loading,
  small,
  style,
}: {
  title: string;
  onPress: () => void;
  icon?: IconName;
  variant?: 'primary' | 'secondary' | 'ghost' | 'danger';
  disabled?: boolean;
  loading?: boolean;
  small?: boolean;
  style?: StyleProp<ViewStyle>;
}) {
  const c = useColors();
  const bg = variant === 'primary' ? c.primary : variant === 'danger' ? c.danger : variant === 'secondary' ? c.primarySoft : 'transparent';
  const fg = variant === 'primary' || variant === 'danger' ? c.onPrimary : c.primary;
  return (
    <Pressable
      accessibilityRole="button"
      disabled={disabled || loading}
      onPress={() => {
        haptic();
        onPress();
      }}
      style={({ pressed }) => [
        {
          backgroundColor: bg,
          borderRadius: 14,
          paddingVertical: small ? 8 : 14,
          paddingHorizontal: small ? 12 : 18,
          flexDirection: 'row',
          alignItems: 'center',
          justifyContent: 'center',
          gap: 8,
          flexShrink: 0,
          opacity: disabled ? 0.45 : pressed ? 0.8 : 1,
        },
        style,
      ]}
    >
      {loading ? <ActivityIndicator color={fg} /> : icon ? <Ionicons name={icon} size={small ? 16 : 20} color={fg} /> : null}
      <Text style={{ color: fg, fontWeight: '700', fontSize: small ? 14 : 16 }}>{title}</Text>
    </Pressable>
  );
}

export function IconButton({ icon, onPress, color, size = 22, label }: { icon: IconName; onPress: () => void; color?: string; size?: number; label?: string }) {
  const c = useColors();
  return (
    <Pressable
      accessibilityRole="button"
      accessibilityLabel={label}
      hitSlop={10}
      onPress={onPress}
      style={({ pressed }) => ({ padding: 6, borderRadius: 20, opacity: pressed ? 0.6 : 1 })}
    >
      <Ionicons name={icon} size={size} color={color ?? c.text} />
    </Pressable>
  );
}

export function Chip({ label, selected, onPress, style }: { label: string; selected?: boolean; onPress?: () => void; style?: StyleProp<ViewStyle> }) {
  const c = useColors();
  return (
    <Pressable
      onPress={() => {
        haptic();
        onPress?.();
      }}
      style={[
        {
          paddingVertical: 8,
          paddingHorizontal: 14,
          borderRadius: 999,
          backgroundColor: selected ? c.primary : c.cardAlt,
          borderWidth: 1,
          borderColor: selected ? c.primary : c.border,
        },
        style,
      ]}
    >
      <Text style={{ color: selected ? c.onPrimary : c.text, fontWeight: '600', fontSize: 14 }}>{label}</Text>
    </Pressable>
  );
}

export function Chips<V extends string | number>({ options, value, onChange }: { options: { label: string; value: V }[]; value: V; onChange: (v: V) => void }) {
  return (
    <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
      {options.map((o) => (
        <Chip key={String(o.value)} label={o.label} selected={o.value === value} onPress={() => onChange(o.value)} />
      ))}
    </View>
  );
}

export function Input(props: TextInputProps & { label?: string; suffix?: string }) {
  const c = useColors();
  const { label, suffix, style, ...rest } = props;
  return (
    <View style={{ gap: 6, flexGrow: 1 }}>
      {label ? <T size={13} dim weight="600">{label}</T> : null}
      <View
        style={{
          flexDirection: 'row',
          alignItems: 'center',
          backgroundColor: c.cardAlt,
          borderRadius: 12,
          borderWidth: 1,
          borderColor: c.border,
          paddingHorizontal: 12,
        }}
      >
        <TextInput
          placeholderTextColor={c.textDim}
          style={[{ flex: 1, color: c.text, fontSize: 16, paddingVertical: 12 }, style]}
          {...rest}
        />
        {suffix ? <T dim>{suffix}</T> : null}
      </View>
    </View>
  );
}

export function ListItem({
  icon,
  emoji,
  title,
  subtitle,
  right,
  onPress,
  onLongPress,
}: {
  icon?: IconName;
  emoji?: string;
  title: string;
  subtitle?: string;
  right?: ReactNode;
  onPress?: () => void;
  onLongPress?: () => void;
}) {
  const c = useColors();
  return (
    <Pressable
      onPress={onPress}
      onLongPress={onLongPress}
      disabled={!onPress && !onLongPress}
      style={({ pressed }) => ({ flexDirection: 'row', alignItems: 'center', gap: 12, paddingVertical: 8, opacity: pressed ? 0.6 : 1 })}
    >
      {emoji ? (
        <View style={{ width: 38, height: 38, borderRadius: 12, backgroundColor: c.cardAlt, alignItems: 'center', justifyContent: 'center' }}>
          <Text style={{ fontSize: 20 }}>{emoji}</Text>
        </View>
      ) : icon ? (
        <View style={{ width: 38, height: 38, borderRadius: 12, backgroundColor: c.primarySoft, alignItems: 'center', justifyContent: 'center' }}>
          <Ionicons name={icon} size={20} color={c.primary} />
        </View>
      ) : null}
      <View style={{ flex: 1 }}>
        <T weight="600" numberOfLines={1}>
          {title}
        </T>
        {subtitle ? (
          <T size={13} dim numberOfLines={2}>
            {subtitle}
          </T>
        ) : null}
      </View>
      {right ?? (onPress ? <Ionicons name="chevron-forward" size={18} color={c.textDim} /> : null)}
    </Pressable>
  );
}

export function SwitchRow({ title, subtitle, value, onChange }: { title: string; subtitle?: string; value: boolean; onChange: (v: boolean) => void }) {
  const c = useColors();
  return (
    <Row>
      <View style={{ flex: 1 }}>
        <T weight="600">{title}</T>
        {subtitle ? (
          <T size={13} dim>
            {subtitle}
          </T>
        ) : null}
      </View>
      <Switch value={value} onValueChange={onChange} trackColor={{ true: c.primary, false: c.border }} thumbColor="#fff" />
    </Row>
  );
}

export function Bar({ value, max, color, height = 8 }: { value: number; max: number; color?: string; height?: number }) {
  const c = useColors();
  const pct = max > 0 ? Math.min(1, Math.max(0, value / max)) : 0;
  return (
    <View style={{ height, borderRadius: height, backgroundColor: c.cardAlt, overflow: 'hidden' }}>
      <View style={{ width: `${pct * 100}%`, height, borderRadius: height, backgroundColor: color ?? c.primary }} />
    </View>
  );
}

export function Stepper({ value, onChange, step = 1, min = 0, max = 999, format }: { value: number; onChange: (v: number) => void; step?: number; min?: number; max?: number; format?: (v: number) => string }) {
  const c = useColors();
  const set = (v: number) => {
    haptic();
    onChange(Math.min(max, Math.max(min, Math.round(v * 100) / 100)));
  };
  return (
    <Row gap={14}>
      <IconButton icon="remove-circle" size={34} color={c.primary} onPress={() => set(value - step)} label="Azalt" />
      <T size={20} weight="700" style={{ minWidth: 70, textAlign: 'center' }}>
        {format ? format(value) : String(value)}
      </T>
      <IconButton icon="add-circle" size={34} color={c.primary} onPress={() => set(value + step)} label="Artır" />
    </Row>
  );
}

export function Empty({ emoji, title, text }: { emoji: string; title: string; text?: string }) {
  return (
    <View style={{ alignItems: 'center', padding: 20, gap: 6 }}>
      <Text style={{ fontSize: 40 }}>{emoji}</Text>
      <T weight="700" center>
        {title}
      </T>
      {text ? (
        <T dim center>
          {text}
        </T>
      ) : null}
    </View>
  );
}

export function Pill({ text, color, bg }: { text: string; color?: string; bg?: string }) {
  const c = useColors();
  return (
    <View style={{ backgroundColor: bg ?? c.primarySoft, borderRadius: 999, paddingHorizontal: 10, paddingVertical: 4 }}>
      <Text style={{ color: color ?? c.primary, fontWeight: '700', fontSize: 12 }}>{text}</Text>
    </View>
  );
}

export function Banner({ text, tone = 'info', icon }: { text: string; tone?: 'info' | 'warning' | 'success'; icon?: IconName }) {
  const c = useColors();
  const color = tone === 'warning' ? c.warning : tone === 'success' ? c.success : c.primary;
  return (
    <View style={{ flexDirection: 'row', gap: 10, padding: 12, borderRadius: 14, backgroundColor: `${color}1F`, alignItems: 'flex-start' }}>
      <Ionicons name={icon ?? (tone === 'warning' ? 'warning' : tone === 'success' ? 'checkmark-circle' : 'information-circle')} size={20} color={color} />
      <Text style={{ flex: 1, color: c.text, fontSize: 14, lineHeight: 20 }}>{text}</Text>
    </View>
  );
}
