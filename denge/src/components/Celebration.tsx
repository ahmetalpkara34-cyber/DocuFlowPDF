import { useEffect, useMemo, useRef, useState } from 'react';
import { Animated, Dimensions, Easing, Modal, Text, View } from 'react-native';

import { BADGE_BY_ID, useGamification } from '../hooks/useDerived';
import { useStore } from '../store';
import { useColors } from '../theme';
import { Button, haptic, T } from './ui';

const PIECES = ['🎉', '✨', '💚', '🌟', '🎊', '💧', '🌱', '🍀'];

function Confetti() {
  const { width, height } = Dimensions.get('window');
  const items = useMemo(
    () =>
      Array.from({ length: 26 }, (_, i) => ({
        x: Math.random() * width,
        delay: Math.random() * 600,
        emoji: PIECES[i % PIECES.length],
        v: new Animated.Value(0),
      })),
    [width],
  );
  useEffect(() => {
    Animated.stagger(
      30,
      items.map((p) =>
        Animated.timing(p.v, { toValue: 1, duration: 2200, delay: p.delay, easing: Easing.out(Easing.quad), useNativeDriver: true }),
      ),
    ).start();
  }, [items]);
  return (
    <View pointerEvents="none" style={{ position: 'absolute', inset: 0 }}>
      {items.map((p, i) => (
        <Animated.Text
          key={i}
          style={{
            position: 'absolute',
            left: p.x,
            top: -40,
            fontSize: 22,
            opacity: p.v.interpolate({ inputRange: [0, 0.8, 1], outputRange: [1, 1, 0] }),
            transform: [
              { translateY: p.v.interpolate({ inputRange: [0, 1], outputRange: [0, height * 0.8] }) },
              { rotate: p.v.interpolate({ inputRange: [0, 1], outputRange: ['0deg', `${(i % 2 ? 1 : -1) * 240}deg`] }) },
            ],
          }}
        >
          {p.emoji}
        </Animated.Text>
      ))}
    </View>
  );
}

/** Shows a happiness card + confetti whenever a new badge is earned. */
export function Celebration() {
  const c = useColors();
  const { earned, level } = useGamification();
  const celebrated = useStore((s) => s.celebratedBadges);
  const onboarded = useStore((s) => s.onboarded);
  const markCelebrated = useStore((s) => s.markCelebrated);
  const [queue, setQueue] = useState<string[]>([]);
  const lastLevel = useRef(level.level);
  const [levelUp, setLevelUp] = useState<number | null>(null);

  useEffect(() => {
    if (!onboarded) return;
    const fresh = earned.filter((id) => !celebrated.includes(id) && !queue.includes(id));
    if (fresh.length) {
      setQueue((q) => [...q, ...fresh]);
      haptic('success');
    }
  }, [earned, celebrated, onboarded, queue]);

  useEffect(() => {
    if (level.level > lastLevel.current && onboarded) setLevelUp(level.level);
    lastLevel.current = level.level;
  }, [level.level, onboarded]);

  const id = queue[0];
  const badge = id ? BADGE_BY_ID[id] : null;
  const close = () => {
    if (id) markCelebrated([id]);
    setQueue((q) => q.slice(1));
  };

  if (!badge && levelUp) {
    return (
      <Modal transparent animationType="fade" visible onRequestClose={() => setLevelUp(null)}>
        <View style={{ flex: 1, backgroundColor: '#0008', justifyContent: 'center', padding: 24 }}>
          <Confetti />
          <View style={{ backgroundColor: c.card, borderRadius: 24, padding: 24, gap: 12, alignItems: 'center' }}>
            <Text style={{ fontSize: 64 }}>{level.emoji}</Text>
            <T size={22} weight="800" center>
              Seviye {level.level}: {level.title}!
            </T>
            <T dim center>
              Bahçen büyüyor. Profil &gt; Temalar bölümünde yeni bir renk teması açılmış olabilir. 🎨
            </T>
            <Button title="Harika!" onPress={() => setLevelUp(null)} style={{ alignSelf: 'stretch' }} />
          </View>
        </View>
      </Modal>
    );
  }
  if (!badge) return null;
  return (
    <Modal transparent animationType="fade" visible onRequestClose={close}>
      <View style={{ flex: 1, backgroundColor: '#0008', justifyContent: 'center', padding: 24 }}>
        <Confetti />
        <View style={{ backgroundColor: c.card, borderRadius: 24, padding: 24, gap: 12, alignItems: 'center' }}>
          <T dim weight="700">YENİ ROZET</T>
          <Text style={{ fontSize: 72 }}>{badge.emoji}</Text>
          <T size={22} weight="800" center>
            {badge.title}
          </T>
          <T dim center>
            {badge.desc}
          </T>
          <View style={{ backgroundColor: c.primarySoft, borderRadius: 16, padding: 14 }}>
            <T center style={{ lineHeight: 22 }}>
              {badge.card}
            </T>
          </View>
          <Button title="Teşekkürler 💛" onPress={close} style={{ alignSelf: 'stretch' }} />
        </View>
      </View>
    </Modal>
  );
}
