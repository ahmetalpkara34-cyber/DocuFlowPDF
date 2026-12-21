/**
 * Web / fallback: no health platform. Metro picks index.ios.ts or index.android.ts on devices.
 */
import type { HealthProvider } from './types';

export * from './types';

export function getProviders(): HealthProvider[] {
  return [];
}
