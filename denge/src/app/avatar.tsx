import { router } from 'expo-router';
import { useState, type ReactNode } from 'react';
import { Pressable, Text, View } from 'react-native';

import { AvatarView } from '../components/Avatar';
import { Button, Card, Chip, H, IconButton, Input, Row, Screen, T, haptic } from '../components/ui';
import { useGamification } from '../hooks/useDerived';
import { ACCESSORIES, ANIMALS, applyTone, BACKGROUNDS, FRAMES, isUnlocked, MOTTO_IDEAS, PEOPLE, TONE_SWATCH, unlockHint, type Avatar } from '../lib/avatar';
import { useStore } from '../store';
import { useColors } from '../theme';

type Tab = 'face' | 'color' | 'extra';

export default function AvatarBuilder() {
  const c = useColors();
  const stored = useStore((s) => s.avatar);
  const setAvatar = useStore((s) => s.setAvatar);
  const name = useStore((s) => s.profile.name);
  const { level, earned } = useGamification();
  const [a, setA] = useState<Avatar>(stored);
  const [tab, setTab] = useState<Tab>('face');
  const up = (p: Partial<Avatar>) => {
    haptic();
    setA((x) => ({ ...x, ...p }));
  };
  const isPerson = PEOPLE.includes(a.face);
  const lvl = level.level;

  const random = () => {
    const pick = <X,>(arr: X[]) => arr[Math.floor(Math.random() * arr.length)];
    const faces = [...PEOPLE, ...ANIMALS];
    const acc = ACCESSORIES.filter((x) => isUnlocked(x, lvl, earned));
    const fr = FRAMES.filter((x) => isUnlocked(x, lvl, earned));
    up({ face: pick(faces), tone: Math.floor(Math.random() * 6), bg: pick(BACKGROUNDS), accessory: Math.random() < 0.6 ? pick(acc).emoji : null, frame: pick(fr).id });
  };

  return (
    <Screen title="Avatarın" headerRight={() => <IconButton icon="close" onPress={() => router.back()} label="Kapat" />}>
      <Card style={{ alignItems: 'center', paddingVertical: 24 }}>
        <AvatarView avatar={a} size={120} />
        <T size={20} weight="800">
          {name || 'Sen'}
        </T>
        {a.motto ? <T dim>{a.motto}</T> : null}
        <Button title="Rastgele 🎲" small variant="secondary" onPress={random} />
      </Card>

      <Row gap={8}>
        <Chip label="😀 Yüz" selected={tab === 'face'} onPress={() => setTab('face')} />
        <Chip label="🎨 Renk" selected={tab === 'color'} onPress={() => setTab('color')} />
        <Chip label="👑 Süs" selected={tab === 'extra'} onPress={() => setTab('extra')} />
      </Row>

      {tab === 'face' ? (
        <>
          <Card>
            <H>İnsanlar</H>
            <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
              {PEOPLE.map((f) => (
                <Cell key={f} selected={a.face === f} onPress={() => up({ face: f })}>
                  <Text style={{ fontSize: 28 }}>{applyTone(f, a.tone)}</Text>
                </Cell>
              ))}
            </View>
          </Card>
          {isPerson ? (
            <Card>
              <H>Ten rengi</H>
              <Row gap={10}>
                {TONE_SWATCH.map((col, i) => (
                  <Pressable
                    key={col}
                    onPress={() => up({ tone: i })}
                    accessibilityLabel={`Ten rengi ${i + 1}`}
                    style={{ width: 36, height: 36, borderRadius: 18, backgroundColor: col, borderWidth: 3, borderColor: a.tone === i ? c.primary : 'transparent' }}
                  />
                ))}
              </Row>
            </Card>
          ) : null}
          <Card>
            <H>Hayvanlar ve dahası</H>
            <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
              {ANIMALS.map((f) => (
                <Cell key={f} selected={a.face === f} onPress={() => up({ face: f })}>
                  <Text style={{ fontSize: 28 }}>{f}</Text>
                </Cell>
              ))}
            </View>
          </Card>
        </>
      ) : null}

      {tab === 'color' ? (
        <Card>
          <H>Arka plan</H>
          <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 10 }}>
            {BACKGROUNDS.map((b) => (
              <Pressable
                key={b}
                onPress={() => up({ bg: b })}
                accessibilityLabel={`Renk ${b}`}
                style={{ width: 44, height: 44, borderRadius: 22, backgroundColor: b, borderWidth: 3, borderColor: a.bg === b ? c.primary : c.border }}
              />
            ))}
          </View>
        </Card>
      ) : null}

      {tab === 'extra' ? (
        <>
          <Card>
            <H>Aksesuar</H>
            <T size={13} dim>
              Kilitli olanlar seviye atladıkça ve rozet kazandıkça açılır. 🔓
            </T>
            <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
              <Cell selected={!a.accessory} onPress={() => up({ accessory: null })}>
                <T dim>Yok</T>
              </Cell>
              {ACCESSORIES.map((x) => {
                const open = isUnlocked(x, lvl, earned);
                return (
                  <View key={x.id} style={{ alignItems: 'center', width: 56 }}>
                    <Cell selected={a.accessory === x.emoji} locked={!open} onPress={() => up({ accessory: x.emoji })}>
                      <Text style={{ fontSize: 26 }}>{open ? x.emoji : '🔒'}</Text>
                    </Cell>
                    <T size={10} dim center>
                      {open ? x.label : unlockHint(x)}
                    </T>
                  </View>
                );
              })}
            </View>
          </Card>
          <Card>
            <H>Çerçeve</H>
            <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 8 }}>
              {FRAMES.map((x) => {
                const open = isUnlocked(x, lvl, earned);
                const id = x.id === 'none' ? null : x.id;
                return (
                  <View key={x.id} style={{ alignItems: 'center', width: 56 }}>
                    <Cell selected={a.frame === id} locked={!open} onPress={() => up({ frame: id })}>
                      <Text style={{ fontSize: 24 }}>{open ? x.emoji : '🔒'}</Text>
                    </Cell>
                    <T size={10} dim center>
                      {open ? x.label : unlockHint(x)}
                    </T>
                  </View>
                );
              })}
            </View>
          </Card>
        </>
      ) : null}

      <Card>
        <H>Mottonu yaz</H>
        <Input label="Kısa bir söz (isteğe bağlı)" value={a.motto ?? ''} onChangeText={(t) => setA((x) => ({ ...x, motto: t.slice(0, 40) }))} placeholder="Ör. Her gün biraz daha iyi" />
        <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 6 }}>
          {MOTTO_IDEAS.map((m) => (
            <Chip key={m} label={m} selected={a.motto === m} onPress={() => up({ motto: m })} />
          ))}
        </View>
      </Card>

      <Button
        title="Kaydet"
        icon="checkmark"
        onPress={() => {
          setAvatar({ ...a, motto: a.motto?.trim() });
          router.back();
        }}
      />
    </Screen>
  );
}

function Cell({ selected, onPress, children, locked, bg }: { selected: boolean; onPress: () => void; children: ReactNode; locked?: boolean; bg?: string }) {
  const c = useColors();
  return (
    <Pressable
      onPress={onPress}
      disabled={locked}
      style={{
        width: 52,
        height: 52,
        borderRadius: 14,
        alignItems: 'center',
        justifyContent: 'center',
        backgroundColor: bg ?? c.cardAlt,
        borderWidth: 2.5,
        borderColor: selected ? c.primary : 'transparent',
        opacity: locked ? 0.35 : 1,
      }}
    >
      {children}
    </Pressable>
  );
}
