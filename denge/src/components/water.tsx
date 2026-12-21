import { useState } from 'react';
import { View } from 'react-native';

import { checkWaterGoal, type WaterGoalCheck } from '../lib/nutrition';
import { fmtDec, parseNum } from '../lib/format';
import { useColors } from '../theme';
import { Banner, Chips, Input } from './ui';

/** One glass per 250 ml, filled with water-blue (partially for the last one). */
export function WaterGlasses({ ml, goalMl }: { ml: number; goalMl: number }) {
  const c = useColors();
  const count = Math.max(1, Math.ceil(goalMl / 250));
  return (
    <View style={{ flexDirection: 'row', flexWrap: 'wrap', gap: 6 }}>
      {Array.from({ length: count }, (_, i) => {
        const fill = Math.max(0, Math.min(1, (ml - i * 250) / 250));
        return (
          <View
            key={i}
            style={{
              width: 22,
              height: 30,
              borderWidth: 2,
              borderTopWidth: 0,
              borderColor: fill > 0 ? c.water : c.border,
              borderBottomLeftRadius: 7,
              borderBottomRightRadius: 7,
              overflow: 'hidden',
              justifyContent: 'flex-end',
              backgroundColor: c.dark ? '#0B2530' : '#F0F9FF',
            }}
          >
            <View style={{ height: `${fill * 100}%`, backgroundColor: c.water, opacity: 0.85 }} />
          </View>
        );
      })}
    </View>
  );
}

/** Litre input with quick chips; extreme values are corrected with a friendly note. */
export function WaterGoalInput({ initialMl, recommendedMl, onChange }: { initialMl: number | null; recommendedMl: number; onChange: (ml: number | null) => void }) {
  const [text, setText] = useState(initialMl ? fmtDec(initialMl / 1000, 2) : '');
  const [check, setCheck] = useState<WaterGoalCheck | null>(null);

  const commit = (t: string) => {
    const res = checkWaterGoal(parseNum(t));
    setCheck(res);
    if (res) {
      if (res.note) setText(fmtDec(res.ml / 1000, 2));
      onChange(res.ml);
    } else onChange(null);
  };
  const chips = Array.from(new Set([1.5, 2, 2.5, 3, 3.5, 4, recommendedMl / 1000])).sort((x, y) => x - y);
  const current = check?.ml ?? initialMl;
  return (
    <View style={{ gap: 10 }}>
      <Chips
        options={chips.map((l) => ({ label: `${fmtDec(l)} L${l * 1000 === recommendedMl ? ' ⭐' : ''}`, value: l * 1000 }))}
        value={current ?? -1}
        onChange={(v) => {
          setText(fmtDec(v / 1000, 2));
          setCheck({ ml: v });
          onChange(v);
        }}
      />
      <Input
        value={text}
        onChangeText={(t) => {
          setText(t);
          setCheck(null);
          onChange(checkWaterGoal(parseNum(t))?.ml ?? null);
        }}
        onBlur={() => commit(text)}
        onSubmitEditing={() => commit(text)}
        placeholder={`Ör. ${fmtDec(recommendedMl / 1000)}`}
        keyboardType="decimal-pad"
        suffix="litre"
      />
      {check?.note ? <Banner tone="warning" icon="water" text={check.note} /> : null}
    </View>
  );
}
