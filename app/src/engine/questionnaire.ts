/** Spec §3.8: six behavioural questions, mirrored by the backend's LevelQuestionnaire. */
export interface Question { key: keyof Answers; text: string; options: { value: string; label: string; points: number }[] }
export interface Answers { years: string; league: string; consistentBackhandClear: string; formation: string; recentTournament: string; winRate: string }

export const QUESTIONS: Question[] = [
  { key: 'years', text: 'How long have you played regularly?', options: [
    { value: 'UNDER_1', label: 'Under a year', points: 0 }, { value: 'ONE_TO_3', label: '1 to 3 years', points: 120 },
    { value: 'THREE_TO_10', label: '3 to 10 years', points: 220 }, { value: 'OVER_10', label: 'Over 10 years', points: 280 }] },
  { key: 'league', text: 'Do you play in a league or club team?', options: [
    { value: 'NONE', label: 'No', points: 0 }, { value: 'SOCIAL_LEAGUE', label: 'Social league', points: 80 },
    { value: 'LOWER_DIVISION', label: 'Lower division', points: 180 }, { value: 'UPPER_DIVISION', label: 'Upper division', points: 300 },
    { value: 'NATIONAL', label: 'National level', points: 450 }] },
  { key: 'consistentBackhandClear', text: 'Can you consistently hit a backhand clear to the back line?', options: [
    { value: 'false', label: 'Not yet', points: 0 }, { value: 'true', label: 'Yes', points: 120 }] },
  { key: 'formation', text: 'In doubles, how do you play?', options: [
    { value: 'SIDE_BY_SIDE', label: 'Side by side', points: 0 }, { value: 'MIXED', label: 'A bit of both', points: 40 },
    { value: 'ROTATIONAL', label: 'Rotational attack and defence', points: 90 }] },
  { key: 'recentTournament', text: 'Played a tournament in the last 2 years?', options: [
    { value: 'false', label: 'No', points: 0 }, { value: 'true', label: 'Yes', points: 60 }] },
  { key: 'winRate', text: 'Your win rate against your regular group?', options: [
    { value: 'UNDER_30', label: 'Under 30%', points: -60 }, { value: 'THIRTY_TO_50', label: '30 to 50%', points: 0 },
    { value: 'FIFTY_TO_70', label: '50 to 70%', points: 40 }, { value: 'OVER_70', label: 'Over 70%', points: 80 }] },
];

export function seedRating(a: Answers): { rating: number; rd: number } {
  const total = QUESTIONS.reduce((t, q) => t + (q.options.find((o) => o.value === a[q.key])?.points ?? 0), 1100);
  return { rating: Math.max(1000, Math.min(2000, total)), rd: 300 };
}
