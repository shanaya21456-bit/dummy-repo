/** Port of com.ratedplay.schedule: seats are 1-based, seat 1 = highest rated. */
export interface PlannedRound { round: number; rest: number[]; a: [number, number]; b: [number, number] }

const SIX: [number[], [number, number], [number, number]][] = [
  [[1, 4], [2, 3], [5, 6]], [[2, 5], [1, 3], [4, 6]], [[3, 6], [1, 2], [4, 5]],
  [[1, 5], [2, 6], [3, 4]], [[2, 6], [1, 4], [3, 5]], [[3, 4], [1, 6], [2, 5]],
  [[1, 6], [2, 4], [3, 5]], [[2, 4], [1, 5], [3, 6]], [[3, 5], [1, 4], [2, 6]],
];

export function ladderSchedule(players: number, rounds: number, restarts = 400): PlannedRound[] {
  if (players < 4 || players > 8) throw new Error('Players per court must be 4..8');
  if (players === 6 && rounds === 9) return SIX.map(([rest, a, b], i) => ({ round: i + 1, rest, a, b }));
  const n = players;
  const fours: number[][] = [];
  for (let a = 1; a <= n; a++) for (let b = a + 1; b <= n; b++) for (let c = b + 1; c <= n; c++) for (let d = c + 1; d <= n; d++) fours.push([a, b, c, d]);
  let seed = 31 * n + rounds;
  const rnd = () => ((seed = (seed * 1103515245 + 12345) & 0x7fffffff), seed / 0x7fffffff);
  const grid = () => Array.from({ length: n + 1 }, () => Array<number>(n + 1).fill(0));
  let best: PlannedRound[] = [];
  let bestCost = Infinity;
  for (let t = 0; t < restarts; t++) {
    const games = Array<number>(n + 1).fill(0), playRun = Array<number>(n + 1).fill(0), restRun = Array<number>(n + 1).fill(0);
    const partner = grid(), opponent = grid();
    const plan: PlannedRound[] = [];
    let cost = 0;
    for (let i = 1; i <= rounds; i++) {
      const target = (i * 4) / n;
      let pick: [[number, number], [number, number]] | null = null;
      let pickCost = Infinity;
      let ties = 0;
      for (const f of fours) {
        const splits: [[number, number], [number, number]][] = [[[f[0], f[1]], [f[2], f[3]]], [[f[0], f[2]], [f[1], f[3]]], [[f[0], f[3]], [f[1], f[2]]]];
        for (const sp of splits) {
          let c = 0;
          for (let s = 1; s <= n; s++) {
            const plays = f.includes(s);
            c += 100 * (games[s] + (plays ? 1 : 0) - target) ** 2;
            if (plays) { if (playRun[s] >= 4) c += 15 * (playRun[s] - 3); } else if (restRun[s] > 0) c += 25 * restRun[s];
          }
          const pa = partner[sp[0][0]][sp[0][1]], pb = partner[sp[1][0]][sp[1][1]];
          c += 40 * (pa * (pa + 1) + pb * (pb + 1));
          for (const x of sp[0]) for (const y of sp[1]) c += 6 * opponent[x][y];
          if (c < pickCost - 1e-9) { pickCost = c; pick = sp; ties = 1; }
          else if (Math.abs(c - pickCost) <= 1e-9 && rnd() * ++ties < 1) pick = sp;
        }
      }
      const [a, b] = pick!;
      const rest: number[] = [];
      for (let s = 1; s <= n; s++) {
        if (a.includes(s) || b.includes(s)) { games[s]++; playRun[s]++; restRun[s] = 0; } else { rest.push(s); restRun[s]++; playRun[s] = 0; }
      }
      partner[a[0]][a[1]]++; partner[a[1]][a[0]]++; partner[b[0]][b[1]]++; partner[b[1]][b[0]]++;
      for (const x of a) for (const y of b) { opponent[x][y]++; opponent[y][x]++; }
      plan.push({ round: i, rest, a, b });
      cost += pickCost;
    }
    let mn = Infinity, mx = 0, never = 0;
    for (let s = 1; s <= n; s++) { mn = Math.min(mn, games[s]); mx = Math.max(mx, games[s]); for (let u = s + 1; u <= n; u++) if (!partner[s][u]) never++; }
    cost += 100 * (mx - mn) + 20 * never;
    if (cost < bestCost) { bestCost = cost; best = plan; }
  }
  return best;
}

/** Climb (Mexicano): rest fairly, then 1st+4th vs 2nd+3rd by live standings. */
export function climbNextRound(round: number, players: number, history: { rest: number[] }[], standings: number[]): PlannedRound {
  const rests = Array<number>(players + 1).fill(0), games = Array<number>(players + 1).fill(0);
  const last = history.length ? history[history.length - 1].rest : [];
  history.forEach((h) => { for (let s = 1; s <= players; s++) (h.rest.includes(s) ? rests : games)[s]++; });
  const order = [...standings].sort((x, y) =>
    (last.includes(x) ? 1 : 0) - (last.includes(y) ? 1 : 0) || rests[x] - rests[y] || games[y] - games[x] || standings.indexOf(x) - standings.indexOf(y));
  const rest = order.slice(0, players - 4);
  const on = standings.filter((s) => !rest.includes(s));
  return { round, rest, a: [on[0], on[3]], b: [on[1], on[2]] };
}
