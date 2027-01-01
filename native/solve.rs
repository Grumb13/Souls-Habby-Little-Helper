//! Beregningerne fra Bingo.kt, Mimic.kt og SweetGift.kt. Reglerne er forklaret dér; rækkefølgen af alle valg skal være
//! den samme her, ellers bliver rådene forskellige (NativeTest sammenligner dem).

use super::Stop;
use std::cmp::Reverse;
use std::collections::{HashMap, HashSet};
use std::hash::{BuildHasherDefault, Hasher};
use std::time::{Duration, Instant};

/// Hurtig nøgle til opslag på ét tal; standarden er lavet til fjendtlige nøgler.
#[derive(Default)]
struct Mix(u64);
impl Hasher for Mix {
    fn finish(&self) -> u64 { self.0 }
    fn write(&mut self, _: &[u8]) { unreachable!() }
    fn write_u64(&mut self, v: u64) { let h = v.wrapping_mul(0x9E37_79B9_7F4A_7C15); self.0 = h ^ (h >> 32); }
}
type Map<V> = HashMap<u64, V, BuildHasherDefault<Mix>>;

// ---------------------------------------------------------------- Magic Bingo

/// Værdien af hvert lukket felt som første træk. false: afbrudt.
pub fn bingo(lines: &[i32], free: u32, left: u32, chest: bool, stop: &mut Stop, out: &mut [i32]) -> bool {
    let full = (1usize << free) - 1;
    let mut value = vec![0f32; full + 1];
    for m in (0..=full).rev() {
        if m & 0x3fff == 0 && stop.now() { return false; }
        let j = m.count_ones();
        if j > left { continue; }
        if j == left {
            let n: i32 = lines.iter().map(|&l| (m as i32 & l == l) as i32).sum();
            value[m] = if chest { (if n >= 4 { 1.0 } else { 0.0 }) + 1e-4 * n as f32 }
                else if n <= 4 { n as f32 } else { 4.0 + 1e-3 * (n - 4) as f32 };
            continue;
        }
        let mut rest = full & !m;
        let (mut sum, mut best) = (0f32, -1f32);
        while rest != 0 {
            let v = value[m | rest.isolate_lowest_one()];
            rest &= rest - 1;
            sum += v;
            if v > best { best = v; }
        }
        value[m] = if j % 2 == 0 { best } else { sum / (free - j) as f32 };
    }
    for (i, o) in out.iter_mut().enumerate() { *o = value[1 << i].to_bits() as i32; }
    true
}

// ---------------------------------------------------------------- Mimic Capture

const NEAR: [u64; 49] = near();
const EDGE: u64 = edge();
const TRY: usize = 400;
const MAX_PENS: usize = 60_000;
const MAX_STEPS: u32 = 100_000;
const MORE_STEPS: u32 = 10_000;
const ADAPTIVE_BUDGET: Duration = Duration::from_millis(250);

const fn near() -> [u64; 49] {
    let mut out = [0; 49];
    let mut i = 0;
    while i < 49 {
        let (r, c) = (i / 7, i % 7);
        let low = c % 2;
        let to = [(r - 1, c), (r + 1, c), (r - 1 + low, c - 1), (r + low, c - 1), (r - 1 + low, c + 1), (r + low, c + 1)];
        let mut j = 0;
        while j < 6 {
            let (y, x) = to[j];
            if y >= 0 && y < 7 && x >= 0 && x < 7 { out[i as usize] |= 1 << (y * 7 + x); }
            j += 1;
        }
        i += 1;
    }
    out
}

const fn edge() -> u64 {
    let mut m = 0;
    let mut i = 0;
    while i < 49 { if i / 7 == 0 || i / 7 == 6 || i % 7 == 0 || i % 7 == 6 { m |= 1 << i; } i += 1; }
    m
}

struct Bits(u64);
impl Iterator for Bits {
    type Item = u32;
    #[inline(always)]
    fn next(&mut self) -> Option<u32> {
        if self.0 == 0 { return None; }
        let i = self.0.trailing_zeros();
        self.0 &= self.0 - 1;
        Some(i)
    }
}

#[inline(always)]
fn around(m: u64) -> u64 { Bits(m).fold(0, |r, i| r | NEAR[i as usize]) }

fn reach(open: u64, at: u32) -> u64 {
    let mut seen = 1 << at;
    let mut front = seen;
    while front != 0 { front = around(front) & open & !seen; seen |= front; }
    seen
}

fn hops(open: u64, at: u32) -> u64 {
    let mut ring = EDGE & open;
    let mut seen = ring;
    if ring & 1 << at != 0 { return 0; }
    let near = NEAR[at as usize];
    while ring != 0 {
        if ring & near != 0 { return ring & near; }
        ring = around(ring) & open & !seen;
        seen |= ring;
    }
    0
}

pub struct Advice { pub cell: i32, pub area: u32, pub chance: f32, pub bombs: i32, pub walls: u64, pub usual: bool }

const RANK: [u8; 49] = rank();
const SIDES: [[i32; 6]; 49] = sides();
const HIGH: [usize; 6] = [0, 1, 4, 5, 2, 3];
const LOW: [usize; 6] = [0, 1, 2, 3, 4, 5];
const NONE: usize = 9;
const THEN: [usize; 6] = [NONE, 5, 4, 0, 1, 3];

const fn rank() -> [u8; 49] {
    let order = [42, 43, 44, 45, 46, 47, 48, 35, 41, 28, 34, 21, 27, 14, 20, 7, 13, 0, 1, 2, 3, 4, 5, 6];
    let mut out = [0; 49];
    let mut i = 0;
    while i < order.len() { out[order[i]] = i as u8; i += 1; }
    out
}

const fn sides() -> [[i32; 6]; 49] {
    let mut out = [[-1; 6]; 49];
    let mut i = 0;
    while i < 49 {
        let (r, c) = (i / 7, i % 7);
        let up = r - 1 + c % 2;
        let to = [(r - 1, c), (r + 1, c), (up, c - 1), (up, c + 1), (up + 1, c - 1), (up + 1, c + 1)];
        let mut j = 0;
        while j < 6 {
            let (y, x) = to[j];
            if y >= 0 && y < 7 && x >= 0 && x < 7 { out[i as usize][j] = y * 7 + x; }
            j += 1;
        }
        i += 1;
    }
    out
}

fn jump(open: u64, at: u32) -> Option<u32> {
    if EDGE >> at & 1 != 0 { return None; }
    let near = NEAR[at as usize];
    let mut seen = 1 << at;
    let mut front = seen;
    loop {
        front = around(front) & open & !seen;
        seen |= front;
        if front == 0 { return None; }
        if front & EDGE != 0 { break; }
    }
    let mut back = 1u64 << Bits(front & EDGE).min_by_key(|&i| RANK[i as usize])?;
    while back & near == 0 { back = around(back) & open & !(1 << at); }
    let to = back & near;
    if to & (to - 1) == 0 { return Some(to.trailing_zeros()); }
    let s = &SIDES[at as usize];
    let free = |d: usize| d != NONE && s[d] >= 0 && to >> s[d] & 1 != 0;
    if free(2) && free(3) && !free(0) { return Some(s[3] as u32); }
    let a = *(if at % 7 % 2 == 1 { &LOW } else { &HIGH }).iter().find(|&&d| free(d))?;
    let b = THEN[a];
    let c = if b == NONE { NONE } else { THEN[b] };
    Some(s[if free(c) { c } else if free(b) { b } else { a }] as u32)
}

#[derive(Clone, Copy)]
struct Pen { inside: u64, walls: u64 }

fn largest(pens: &mut [Pen]) { pens.sort_by_key(|p| (Reverse(p.inside.count_ones()), p.walls.count_ones())); }

pub fn mimic(open: u64, at: u32, bombs: i32, trust: bool, stop: &mut Stop) -> Option<Advice> {
    if bombs <= 0 || EDGE & 1 << at != 0 || hops(open, at) == 0 { return None; }
    let mut all = Vec::new();
    pens(open, 1 << at, 0, bombs as u32, &mut all, stop);
    if stop.now() { return None; }
    largest(&mut all);
    if trust {
        let found = usual(open, at, bombs, &all, stop);
        if found.is_some() { return found; }
        if stop.now() { return None; }
    } else {
        let mut seen = Map::default();
        for p in &all {
            seen.clear();
            let cell = safe_order(open, p.walls, at, &mut seen, stop);
            if stop.often() { return None; }
            if cell >= 0 { return Some(Advice { cell, area: p.inside.count_ones(), chance: 1.0, bombs: p.walls.count_ones() as i32, walls: p.walls, usual: false }); }
        }
        if bombs > 1 {
            if let Some(a) = adaptive(open, at, bombs, &all, stop) { return Some(a); }
            if stop.now() { return None; }
        }
    }
    let mut few = all.clone();
    few.sort_by_key(|p| (p.walls.count_ones(), Reverse(p.inside.count_ones())));
    let mut known = HashSet::new();
    let mut pool: Vec<Pen> = all.iter().take(TRY / 2).filter(|p| known.insert(p.walls)).copied().collect();
    for p in few {
        if pool.len() >= TRY { break; }
        if known.insert(p.walls) { pool.push(p); }
    }
    let mut best: Option<Advice> = None;
    let mut odds = Odds { start: open, walls: 0, seen: Map::default() };
    for p in pool {
        odds.walls = p.walls;
        odds.seen.clear();
        let v = odds.value(p.walls, at, stop);
        if stop.now() { return None; }
        if v > best.as_ref().map_or(0.0, |b| b.chance) {
            best = Some(Advice { cell: odds.first(p.walls, at, stop), area: p.inside.count_ones(), chance: v, bombs: p.walls.count_ones() as i32, walls: p.walls, usual: false });
            if stop.now() { return None; }
        }
    }
    best
}

fn usual(open: u64, at: u32, bombs: i32, pens: &[Pen], stop: &mut Stop) -> Option<Advice> {
    let mut seen = Map::default();
    for same in pens.chunk_by(|a, b| a.inside.count_ones() == b.inside.count_ones()) {
        let mut plan = None;
        for p in same {
            let advice = |cell, usual| Some(Advice { cell, area: p.inside.count_ones(), chance: 1.0, bombs: p.walls.count_ones() as i32, walls: p.walls, usual });
            seen.clear();
            let cell = usual_order(open, p.walls, at, &mut seen, stop);
            if stop.often() { return None; }
            if cell < 0 { continue; }
            seen.clear();
            let safe = safe_order(open, p.walls, at, &mut seen, stop);
            if stop.often() { return None; }
            if safe >= 0 { return advice(safe, false); }
            if plan.is_none() { plan = advice(cell, true); }
        }
        if plan.is_some() { return plan; }
    }
    let found = Search { seen: Map::default(), steps: 0, limit: MAX_STEPS, stopped: false, all: false, stop }.plan(open, at, bombs);
    if found.is_some() || stop.now() { return found; }
    Search { seen: Map::default(), steps: 0, limit: MAX_STEPS, stopped: false, all: true, stop }.plan(open, at, bombs)
}

fn usual_order(open: u64, left: u64, at: u32, seen: &mut Map<i32>, stop: &mut Stop) -> i32 {
    if left == 0 || stop.often() { return -1; }
    let key = left * 49 + at as u64;
    if let Some(&v) = seen.get(&key) { return v; }
    let mut found = -1;
    for b in Bits(left & !(1 << at)) {
        let o = open & !(1 << b);
        let ok = match jump(o, at) {
            None => true,
            Some(n) => EDGE >> n & 1 == 0 && usual_order(o, left & !(1 << b), n, seen, stop) >= 0,
        };
        if ok { found = b as i32; break; }
    }
    seen.insert(key, found);
    found
}

struct Search<'a> { seen: Map<i32>, steps: u32, limit: u32, stopped: bool, all: bool, stop: &'a mut Stop }

impl Search<'_> {
    fn plan(&mut self, open: u64, at: u32, bombs: i32) -> Option<Advice> {
        let first = self.bomb(open, at, bombs);
        if first < 0 { return None; }
        let mut best = self.play(open, at, bombs, first)?;
        // Der er en plan. Brug lidt mere tid på at se, om en anden første bombe giver en større indhegning.
        self.limit = MAX_STEPS.min(self.steps + MORE_STEPS);
        for b in Bits(open & !(1 << at)) {
            if b as i32 == first || self.stopped { continue; }
            if let Some(p) = self.play(open, at, bombs, b as i32) { if p.area > best.area { best = p; } }
        }
        if self.stop.now() { None } else { Some(best) }
    }

    /// Spil planen til ende fra [first] for at se, hvor stor indhegningen bliver. None: den bombe vinder ikke.
    fn play(&mut self, open: u64, at: u32, bombs: i32, first: i32) -> Option<Advice> {
        let (mut o, mut a, mut used, mut walls, mut b) = (open, at, 0, 0, first);
        loop {
            o &= !(1 << b);
            walls |= 1 << b;
            used += 1;
            let Some(n) = jump(o, a) else {
                return Some(Advice { cell: first, area: reach(o, a).count_ones(), chance: 1.0, bombs: used, walls, usual: true });
            };
            if EDGE >> n & 1 != 0 { return None; }
            a = n;
            b = self.bomb(o, a, bombs - used);
            if b < 0 { return None; }
        }
    }

    fn bomb(&mut self, open: u64, at: u32, bombs: i32) -> i32 {
        if bombs == 0 { return -1; }
        let key = open * 49 + at as u64;
        if let Some(&v) = self.seen.get(&key) { return v; }
        self.steps += 1;
        if self.steps > self.limit || self.steps & 63 == 0 && self.stop.now() { self.stopped = true; }
        if self.stopped { return -1; }
        let mut found = -1;
        if self.all || ways(open, at, bombs) <= bombs {
            let mut tries = Vec::new();
            for b in Bits(open & !(1 << at)) {
                let o = open & !(1 << b);
                let Some(n) = jump(o, at) else { found = b as i32; break };
                if EDGE >> n & 1 != 0 { continue; }
                let w = ways(o, n, bombs - 1);
                if self.all || w < bombs { tries.push((w, b, n)); }
            }
            if found < 0 {
                tries.sort_unstable();
                for (_, b, n) in tries {
                    if self.bomb(open & !(1 << b), n, bombs - 1) >= 0 { found = b as i32; break; }
                    if self.stopped { return -1; }
                }
            }
        }
        self.seen.insert(key, found);
        found
    }
}

/// Antal veje til kanten uden fælles felter, højst `max` + 1.
fn ways(open: u64, at: u32, max: i32) -> i32 {
    const FREE: u8 = 255;
    const FIRST: u8 = 254;
    let at = at as u8;
    let (mut next, mut prev) = ([FREE; 49], [FREE; 49]);
    let (mut ends, mut found) = (0u64, 0);
    while found <= max {
        let mut by = [FREE; 98];
        let mut queue = [0u8; 98];
        let (mut head, mut tail, mut hit) = (0, 0, FREE);
        macro_rules! go { ($to:expr, $from:expr) => {{ let to = $to; if by[to as usize] == FREE { by[to as usize] = $from; queue[tail] = to; tail += 1; } }} }
        for i in Bits(NEAR[at as usize] & open) { if prev[i as usize] != at { go!(2 * i as u8, FIRST); } }
        while head < tail {
            let s = queue[head];
            head += 1;
            let u = s / 2;
            let p = prev[u as usize];
            if s & 1 == 0 {
                if p == FREE { go!(s + 1, s); } else if p != at { go!(2 * p + 1, s); }
            } else {
                if EDGE >> u & 1 != 0 && ends >> u & 1 == 0 { hit = s; break; }
                if p != FREE { go!(2 * u, s); }
                for i in Bits(NEAR[u as usize] & open & !(1 << at)) { if next[u as usize] != i as u8 { go!(2 * i as u8, s); } }
            }
        }
        if hit == FREE { break; }
        ends |= 1 << (hit / 2);
        let mut s = hit;
        while by[s as usize] != FIRST {
            let p = by[s as usize];
            if p & 1 == 0 && s & 1 == 1 && p / 2 != s / 2 { next[s as usize / 2] = FREE; prev[p as usize / 2] = FREE; }
            s = p;
        }
        s = hit;
        while by[s as usize] != FIRST {
            let p = by[s as usize];
            if p & 1 == 1 && s & 1 == 0 && p / 2 != s / 2 { next[p as usize / 2] = s / 2; prev[s as usize / 2] = p / 2; }
            s = p;
        }
        prev[s as usize / 2] = at;
        found += 1;
    }
    found
}

fn adaptive(open: u64, at: u32, bombs: i32, all: &[Pen], stop: &mut Stop) -> Option<Advice> {
    let candidates = all.iter().fold(0, |m, p| m | p.walls) & !(1 << at);
    let begun = Instant::now();
    let mut best = Advice { cell: -1, area: 0, chance: 1.0, bombs, walls: 0, usual: false };
    for b in Bits(candidates) {
        if stop.now() { return None; }
        if begun.elapsed() > ADAPTIVE_BUDGET { break; }
        let o = open & !(1 << b);
        let h = hops(o, at);
        if h & EDGE != 0 { continue; }
        if h == 0 {
            let area = reach(o, at).count_ones();
            if area > best.area { best = Advice { cell: b as i32, area, chance: 1.0, bombs: 1, walls: 1 << b, usual: false }; }
            continue;
        }
        let (mut area, mut most, mut ok) = (u32::MAX, 1, true);
        for n in Bits(h) {
            let Some((a, used)) = fixed_safe(o, n, bombs - 1, best.area, stop) else { ok = false; break };
            area = area.min(a);
            most = most.max(used + 1);
        }
        if stop.yes { return None; }
        if ok && area > best.area { best = Advice { cell: b as i32, area, chance: 1.0, bombs: most, walls: 1 << b, usual: false }; }
    }
    if best.cell >= 0 { Some(best) } else { None }
}

/// Areal og antal bomber i den største sikre indhegning, der er større end `min`.
fn fixed_safe(open: u64, at: u32, bombs: i32, min: u32, stop: &mut Stop) -> Option<(u32, i32)> {
    if bombs <= 0 || EDGE & 1 << at != 0 { return None; }
    if hops(open, at) == 0 {
        let area = reach(open, at).count_ones();
        return if area > min { Some((area, 0)) } else { None };
    }
    let mut sub = Vec::new();
    pens(open, 1 << at, 0, bombs as u32, &mut sub, stop);
    if stop.yes { return None; }
    largest(&mut sub);
    let mut seen = Map::default();
    for p in sub {
        let area = p.inside.count_ones();
        if stop.often() || area <= min { return None; }
        seen.clear();
        if safe_order(open, p.walls, at, &mut seen, stop) >= 0 { return Some((area, p.walls.count_ones() as i32)); }
    }
    None
}

fn pens(open: u64, inside: u64, walls: u64, max: u32, out: &mut Vec<Pen>, stop: &mut Stop) {
    if stop.often() || out.len() >= MAX_PENS { return; }
    let next = around(inside) & open & !inside & !walls;
    let w = walls | next & EDGE;
    let used = w.count_ones();
    if used > max { return; }
    let free = next & !EDGE;
    if free == 0 { out.push(Pen { inside, walls: w }); return; }
    if used == max {
        let mut cur = inside | free;
        let mut front = free;
        while front != 0 {
            let more = around(front) & open & !cur & !w;
            if more & EDGE != 0 { return; }
            cur |= more;
            front = more;
        }
        out.push(Pen { inside: cur, walls: w });
        return;
    }
    let (mut pick, mut most) = (0, -1);
    for i in Bits(free) {
        let e = (NEAR[i as usize] & open & EDGE & !w).count_ones() as i32;
        if e > most { most = e; pick = 1 << i; if e >= 3 { break; } }
    }
    pens(open, inside | pick, w, max, out, stop);
    pens(open, inside, w | pick, max, out, stop);
}

fn safe_order(open: u64, left: u64, at: u32, seen: &mut Map<i32>, stop: &mut Stop) -> i32 {
    if stop.often() { return -1; }
    if left == 0 { return if hops(open, at) == 0 { 0 } else { -1 }; }
    let key = left * 49 + at as u64;
    if let Some(&v) = seen.get(&key) { return v; }
    let mut found = -1;
    for b in Bits(left & !(1 << at)) {
        let (o, rest) = (open & !(1 << b), left & !(1 << b));
        let h = hops(o, at);
        if h & EDGE != 0 { continue; }
        if Bits(h).all(|n| safe_order(o, rest, n, seen, stop) >= 0) { found = b as i32; break; }
    }
    seen.insert(key, found);
    found
}

struct Odds { start: u64, walls: u64, seen: Map<f32> }

impl Odds {
    fn value(&mut self, left: u64, at: u32, stop: &mut Stop) -> f32 {
        if stop.often() { return 0.0; }
        if EDGE & 1 << at != 0 { return 0.0; }
        if left == 0 { return if hops(self.start & !self.walls, at) == 0 { 1.0 } else { 0.0 }; }
        let key = left * 49 + at as u64;
        if let Some(&v) = self.seen.get(&key) { return v; }
        let mut v = 0f32;
        for b in Bits(left & !(1 << at)) { v = v.max(self.after(left, at, b, stop)); }
        self.seen.insert(key, v);
        v
    }

    fn after(&mut self, left: u64, at: u32, b: u32, stop: &mut Stop) -> f32 {
        let rest = left & !(1 << b);
        let h = hops(self.start & !(self.walls & !rest), at);
        if h == 0 { return 1.0; }
        let mut sum = 0f32;
        for n in Bits(h) { sum += self.value(rest, n, stop); }
        sum / h.count_ones() as f32
    }

    fn first(&mut self, left: u64, at: u32, stop: &mut Stop) -> i32 {
        let (mut cell, mut top) = (-1, -1f32);
        for b in Bits(left & !(1 << at)) {
            let v = self.after(left, at, b, stop);
            if v > top { top = v; cell = b as i32; }
        }
        cell
    }
}

// ---------------------------------------------------------------- Sweet Gift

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
