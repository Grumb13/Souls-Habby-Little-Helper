//! Mimic Capture: den bedste indhegning (Mimic.kt, MimicAdvisor.kt og MimicOdds.kt).
//! Rækkefølgen af alle valg skal være den samme som i Kotlin, ellers bliver rådene forskellige (NativeTest sammenligner dem).

use super::bits::{Bits, Map};
use super::java::Stop;
use super::mimic_board::{around, hops, jump, reach, EDGE, NEAR};
use super::mimic_search::{Search, MAX_STEPS};
use std::cmp::Reverse;
use std::collections::HashSet;
use std::time::{Duration, Instant};

const TRY: usize = 400;
const MAX_PENS: usize = 60_000;
const ADAPTIVE_BUDGET: Duration = Duration::from_millis(250);

pub struct Advice { pub cell: i32, pub area: u32, pub chance: f32, pub bombs: i32, pub walls: u64, pub usual: bool }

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
