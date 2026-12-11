export type BandCode = 'E' | 'D' | 'C' | 'B' | 'A' | 'OPEN';
export interface Band { code: BandCode; label: string; min: number; max: number }

export const BANDS: Band[] = [
  { code: 'E', label: 'Newcomer', min: -Infinity, max: 1200 },
  { code: 'D', label: 'Social', min: 1200, max: 1400 },
  { code: 'C', label: 'Intermediate', min: 1400, max: 1600 },
  { code: 'B', label: 'Advanced', min: 1600, max: 1800 },
  { code: 'A', label: 'Competitive', min: 1800, max: 2000 },
  { code: 'OPEN', label: 'Elite', min: 2000, max: Infinity },
];

export const bandOf = (rating: number): Band => BANDS.find((b) => rating >= b.min && rating < b.max)!;
export const bandByCode = (code: BandCode): Band => BANDS.find((b) => b.code === code)!;
export const pointsToNextBand = (rating: number) => {
  const b = bandOf(rating);
  return b.code === 'OPEN' ? 0 : Math.ceil(b.max - rating);
};
export const storedBounds = (b: Band) => ({ min: Number.isFinite(b.min) ? b.min : 0, max: Number.isFinite(b.max) ? b.max : 4000 });

/** Spec §3.2 + §3.10: ±overlap, upper bound checked against the 90-day peak. */
export function isEligible(current: number, peak90d: number, floor: number | null, bandMin: number, bandMax: number, overlap = 50) {
  const upper = Math.max(current, peak90d, floor ?? -Infinity);
  return upper < bandMax + overlap && current >= bandMin - overlap;
}
