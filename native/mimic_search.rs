//! Mimic Capture: prøver alle bomber i alle rækkefølger (MimicSearch.kt).
//! Rækkefølgen af alle valg skal være den samme som i Kotlin, ellers bliver rådene forskellige (NativeTest sammenligner dem).

use super::bits::{Bits, Map};
use super::java::Stop;
use super::mimic::Advice;
use super::mimic_board::{jump, reach, EDGE, NEAR};

pub const MAX_STEPS: u32 = 100_000;
const MORE_STEPS: u32 = 10_000;

pub struct Search<'a> { pub seen: Map<i32>, pub steps: u32, pub limit: u32, pub stopped: bool, pub all: bool, pub stop: &'a mut Stop }

impl Search<'_> {
    pub fn plan(&mut self, open: u64, at: u32, bombs: i32) -> Option<Advice> {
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
