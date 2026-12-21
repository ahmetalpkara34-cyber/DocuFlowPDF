import { Text, View } from 'react-native';

import { applyTone, FRAMES, type Avatar } from '../lib/avatar';
import { useStore } from '../store';

export function AvatarView({ avatar, size = 64 }: { avatar?: Avatar; size?: number }) {
  const stored = useStore((s) => s.avatar);
  const a = avatar ?? stored;
  const frame = FRAMES.find((f) => f.id === a.frame);
  const ring = frame?.colors.length ? Math.max(3, size * 0.06) : 0;
  const colors = frame?.colors ?? [];
  const inner = (
    <View style={{ width: size, height: size, borderRadius: size / 2, backgroundColor: a.bg, alignItems: 'center', justifyContent: 'center' }}>
      <Text style={{ fontSize: size * 0.58, lineHeight: size * 0.75 }}>{applyTone(a.face, a.tone)}</Text>
    </View>
  );
  return (
    <View style={{ width: size + ring * 2, height: size + ring * 2 }}>
      {ring ? (
        <View
          style={{
            position: 'absolute',
            inset: 0,
            borderRadius: size,
            borderWidth: ring,
            borderTopColor: colors[0],
            borderRightColor: colors[1 % colors.length],
            borderBottomColor: colors[2 % colors.length],
            borderLeftColor: colors[3 % colors.length],
          }}
        />
      ) : null}
      <View style={{ position: 'absolute', top: ring, left: ring }}>{inner}</View>
      {a.accessory ? (
        <Text style={{ position: 'absolute', right: -size * 0.04, top: -size * 0.06, fontSize: size * 0.34 }}>{a.accessory}</Text>
      ) : null}
    </View>
  );
}
