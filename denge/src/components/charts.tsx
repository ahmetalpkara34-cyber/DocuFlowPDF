import type { ReactNode } from 'react';
import { View } from 'react-native';
import Svg, { Circle, Line, Path, Rect, Text as SvgText } from 'react-native-svg';

import { useColors } from '../theme';
import { T } from './ui';

export function Ring({
  size = 180,
  stroke = 16,
  progress,
  color,
  track,
  children,
}: {
  size?: number;
  stroke?: number;
  progress: number;
  color: string;
  track?: string;
  children?: ReactNode;
}) {
  const c = useColors();
  const r = (size - stroke) / 2;
  const circ = 2 * Math.PI * r;
  const p = Math.max(0, Math.min(1, progress));
  return (
    <View style={{ width: size, height: size, alignItems: 'center', justifyContent: 'center' }}>
      <Svg width={size} height={size} style={{ position: 'absolute' }}>
        <Circle cx={size / 2} cy={size / 2} r={r} stroke={track ?? c.cardAlt} strokeWidth={stroke} fill="none" />
        {p > 0 ? (
          <Circle
            cx={size / 2}
            cy={size / 2}
            r={r}
            stroke={color}
            strokeWidth={stroke}
            fill="none"
            strokeLinecap="round"
            strokeDasharray={`${circ} ${circ}`}
            strokeDashoffset={circ * (1 - p)}
            transform={`rotate(-90 ${size / 2} ${size / 2})`}
          />
        ) : null}
      </Svg>
      {children}
    </View>
  );
}

/** Simple weight line chart with optional goal line. */
export function LineChart({
  points,
  goal,
  height = 170,
  width = 320,
  unit = 'kg',
}: {
  points: { label: string; value: number }[];
  goal?: number;
  height?: number;
  width?: number;
  unit?: string;
}) {
  const c = useColors();
  if (points.length === 0) return null;
  const vals = points.map((p) => p.value).concat(goal !== undefined ? [goal] : []);
  let min = Math.min(...vals);
  let max = Math.max(...vals);
  if (max - min < 2) {
    min -= 1;
    max += 1;
  }
  const padL = 34;
  const padB = 20;
  const padT = 10;
  const w = width - padL - 8;
  const h = height - padB - padT;
  const x = (i: number) => padL + (points.length === 1 ? w / 2 : (i * w) / (points.length - 1));
  const y = (v: number) => padT + h - ((v - min) / (max - min)) * h;
  const d = points.map((p, i) => `${i === 0 ? 'M' : 'L'}${x(i).toFixed(1)},${y(p.value).toFixed(1)}`).join(' ');
  const ticks = [min, (min + max) / 2, max];
  const labelEvery = Math.ceil(points.length / 5);
  return (
    <Svg width={width} height={height}>
      {ticks.map((t, i) => (
        <SvgText key={i} x={2} y={y(t) + 4} fontSize={10} fill={c.textDim}>
          {t.toFixed(1)}
        </SvgText>
      ))}
      {ticks.map((t, i) => (
        <Line key={`l${i}`} x1={padL} x2={width} y1={y(t)} y2={y(t)} stroke={c.border} strokeWidth={1} />
      ))}
      {goal !== undefined ? (
        <>
          <Line x1={padL} x2={width} y1={y(goal)} y2={y(goal)} stroke={c.accent} strokeDasharray="6 4" strokeWidth={2} />
          <SvgText x={width - 4} y={y(goal) - 4} fontSize={10} fill={c.accent} textAnchor="end">
            {`hedef ${goal} ${unit}`}
          </SvgText>
        </>
      ) : null}
      <Path d={d} stroke={c.primary} strokeWidth={3} fill="none" strokeLinejoin="round" strokeLinecap="round" />
      {points.map((p, i) => (
        <Circle key={i} cx={x(i)} cy={y(p.value)} r={4} fill={c.card} stroke={c.primary} strokeWidth={2} />
      ))}
      {points.map((p, i) =>
        i % labelEvery === 0 || i === points.length - 1 ? (
          <SvgText key={`t${i}`} x={x(i)} y={height - 4} fontSize={10} fill={c.textDim} textAnchor="middle">
            {p.label}
          </SvgText>
        ) : null,
      )}
    </Svg>
  );
}

/** Grouped bars: eaten vs burned per day, with a target line. */
export function BarChart({
  data,
  target,
  width = 320,
  height = 170,
}: {
  data: { label: string; eaten: number; burned: number }[];
  target: number;
  width?: number;
  height?: number;
}) {
  const c = useColors();
  const max = Math.max(target * 1.2, ...data.map((d) => Math.max(d.eaten, d.burned)), 100);
  const padB = 18;
  const h = height - padB;
  const slot = width / Math.max(1, data.length);
  const bw = Math.min(14, slot / 3);
  const y = (v: number) => h - (v / max) * h;
  return (
    <Svg width={width} height={height}>
      <Line x1={0} x2={width} y1={y(target)} y2={y(target)} stroke={c.accent} strokeDasharray="5 4" strokeWidth={1.5} />
      {data.map((d, i) => {
        const cx = i * slot + slot / 2;
        return (
          <Rect key={`e${i}`} x={cx - bw - 1} y={y(d.eaten)} width={bw} height={Math.max(0, h - y(d.eaten))} rx={4} fill={c.primary} />
        );
      })}
      {data.map((d, i) => {
        const cx = i * slot + slot / 2;
        return <Rect key={`b${i}`} x={cx + 1} y={y(d.burned)} width={bw} height={Math.max(0, h - y(d.burned))} rx={4} fill={c.burn} />;
      })}
      {data.map((d, i) => (
        <SvgText key={`t${i}`} x={i * slot + slot / 2} y={height - 3} fontSize={10} fill={c.textDim} textAnchor="middle">
          {d.label}
        </SvgText>
      ))}
    </Svg>
  );
}

export function Legend({ items }: { items: { color: string; label: string }[] }) {
  return (
    <View style={{ flexDirection: 'row', gap: 14, flexWrap: 'wrap' }}>
      {items.map((i) => (
        <View key={i.label} style={{ flexDirection: 'row', alignItems: 'center', gap: 6 }}>
          <View style={{ width: 10, height: 10, borderRadius: 5, backgroundColor: i.color }} />
          <T size={12} dim>
            {i.label}
          </T>
        </View>
      ))}
    </View>
  );
}
