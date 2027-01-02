//! Beregningen fra SweetGift.kt. Reglerne er forklaret dér.
//! Rækkefølgen af alle valg skal være den samme som i Kotlin, ellers bliver rådene forskellige (NativeTest sammenligner dem).

use super::bits::Bits;

struct Axes { weight: [i32; 36], pair: [u64; 36], gold_first: bool }

impl Axes {
    /// Forventet antal (hvert felt tæller) og chancen for mindst ét (hvert par af grupper tæller én gang), over 36.
    #[inline(always)]
    fn scores(&self, mask: u64) -> (i64, i64) {
        let (mut seen, mut any, mut sum) = (0, 0, 0);
        for i in Bits(mask) {
            let (w, p) = (self.weight[i as usize], self.pair[i as usize]);
            sum += w;
            if seen & p == 0 { seen |= p; any += w; }
        }
        (sum as i64, any as i64)
    }

    /// `fav` er feltet med spillerens favorit (36 = ingen); dens chance går forud for alt andet.
    #[inline(always)]
    fn key(&self, gates: u64, golds: u64, fav: u32, used: i64) -> i64 {
        let pick = self.weight.get(fav as usize).map_or(0, |&w| w as i64);
        let gate = self.scores(gates).1;
        let (gold, spread) = self.scores(golds);
        let (first, second) = if self.gold_first { (gold, gate) } else { (gate, gold) };
        pick << 48 | first << 32 | second << 20 | (2 - used) << 12 | spread
    }
}

fn kind(gates: u64, golds: u64, fav: u32, i: u32) -> u32 { if i == fav { 3 } else if gates >> i & 1 != 0 { 2 } else { (golds >> i & 1) as u32 } }

#[inline(always)]
fn swapped(m: u64, a: u32, b: u32) -> u64 { let d = (m >> a ^ m >> b) & 1; m ^ (d << a | d << b) }

/// Hvor et felt ligger efter byttet.
#[inline(always)]
fn moved(i: u32, a: u32, b: u32) -> u32 { if i == a { b } else if i == b { a } else { i } }

fn swaps(gates: u64, golds: u64, fav: u32, cross: bool, out: &mut Vec<(u32, u32)>) {
    out.clear();
    for i in Bits(gates | golds) {
        let own = kind(gates, golds, fav, i);
        for j in 0..36 {
            if j == i || !cross && j / 6 != i / 6 && j % 6 != i % 6 { continue; }
            let other = kind(gates, golds, fav, j);
            if other == own || other != 0 && j < i { continue; }
            out.push((i.min(j), i.max(j)));
        }
    }
}

/// Antal bytter og felterne: [antal, a1, b1, a2, b2].
pub fn sweet(groups: &[i32], gates: u64, golds: u64, fav: u32, gold_first: bool, budget: i32, cross: bool) -> [i32; 5] {
    let (rows, cols) = groups.split_at(6);
    let count = |g: &[i32], i: usize| g.iter().filter(|&&v| v == g[i]).count() as i32;
    let ax = Axes {
        weight: std::array::from_fn(|i| count(rows, i / 6) * count(cols, i % 6)),
        pair: std::array::from_fn(|i| 1 << (rows[i / 6] * 6 + cols[i % 6])),
        gold_first,
    };
    let mut best = ax.key(gates, golds, fav, 0);
    let mut best_mid = best;
    let mut out = [0, -1, -1, -1, -1];
    if budget < 1 { return out; }
    let (mut one, mut two) = (Vec::with_capacity(1300), Vec::with_capacity(1300));
    swaps(gates, golds, fav, cross, &mut one);
    for &(a, b) in &one {
        let k = ax.key(swapped(gates, a, b), swapped(golds, a, b), moved(fav, a, b), 1);
        if k > best { best = k; best_mid = k; out = [1, a as i32, b as i32, -1, -1]; }
    }
    if budget < 2 { return out; }
    for &(a, b) in &one {
        let (g1, y1, f1) = (swapped(gates, a, b), swapped(golds, a, b), moved(fav, a, b));
        let mid = ax.key(g1, y1, f1, 1);
        swaps(g1, y1, f1, cross, &mut two);
        for &(c, d) in &two {
            if (c, d) == (a, b) { continue; }
            let k = ax.key(swapped(g1, c, d), swapped(y1, c, d), moved(f1, c, d), 2);
            if k > best || k == best && out[0] == 2 && mid > best_mid {
                best = k; best_mid = mid;
                out = [2, a as i32, b as i32, c as i32, d as i32];
            }
        }
    }
    out
}
