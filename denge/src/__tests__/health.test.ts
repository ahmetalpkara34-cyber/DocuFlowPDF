import { describe, expect, it } from '@jest/globals';

import { sumHmsField } from '../health/hmsParse';
import { dayFraction } from '../health/types';
import { appleWorkoutName, healthConnectWorkoutName } from '../health/workoutNames';

describe('health helpers', () => {
  it('sums Huawei HMS field values wherever they are nested', () => {
    const res = {
      isSuccess: true,
      result: {
        samplePoints: [
          { fieldValues: { calories_total: 210.5 }, dataCollector: { name: 'x' } },
          { fieldValues: { calories_total: 40, other: 3 } },
        ],
      },
    };
    expect(sumHmsField(res, /calorie/i)).toBeCloseTo(250.5);
    expect(sumHmsField({ samplePoints: [{ fieldValues: { steps: 5400 } }] }, /step/i)).toBe(5400);
    expect(sumHmsField(null, /step/i)).toBe(0);
  });

  it('computes the elapsed fraction of a day', () => {
    const s = new Date(2026, 0, 1, 0, 0);
    const e = new Date(2026, 0, 2, 0, 0);
    expect(dayFraction(s, e, new Date(2026, 0, 1, 12, 0))).toBeCloseTo(0.5);
    expect(dayFraction(s, e, new Date(2026, 0, 3))).toBe(1);
    expect(dayFraction(s, e, new Date(2025, 11, 31))).toBe(0);
  });

  it('names workouts from Apple and Health Connect codes', () => {
    expect(appleWorkoutName(6).name).toBe('Basketbol');
    expect(appleWorkoutName(46).name).toBe('Yüzme');
    expect(healthConnectWorkoutName(79).name).toBe('Yürüyüş');
    expect(healthConnectWorkoutName(8).name).toBe('Bisiklet');
    expect(healthConnectWorkoutName(999, 'Kürek').name).toBe('Kürek');
  });
});
