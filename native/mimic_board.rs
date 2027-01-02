//! Mimic Capture: pladens felter og mimic'ens hop. Reglerne er forklaret i Mimic.kt og MimicPath.kt.
//! Rækkefølgen af alle valg skal være den samme som i Kotlin, ellers bliver rådene forskellige (NativeTest sammenligner dem).

use super::bits::Bits;

pub const NEAR: [u64; 49] = near();
pub const EDGE: u64 = edge();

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

#[inline(always)]
pub fn around(m: u64) -> u64 { Bits(m).fold(0, |r, i| r | NEAR[i as usize]) }

pub fn reach(open: u64, at: u32) -> u64 {
    let mut seen = 1 << at;
    let mut front = seen;
    while front != 0 { front = around(front) & open & !seen; seen |= front; }
    seen
}

pub fn hops(open: u64, at: u32) -> u64 {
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

pub fn jump(open: u64, at: u32) -> Option<u32> {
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
