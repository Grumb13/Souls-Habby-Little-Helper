//! De tunge pixelløkker fra game/*.kt. Kotlin beslutter alt; her regnes der kun.
//! Hvert tal skal være præcis det samme som i Kotlin-udgaven (NativeTest sammenligner dem).
//! Intet gemmes mellem kald, og alle størrelser tjekkes, før der læses.

// JNI-funktionerne kaldes kun af Java-maskinen, som giver gyldige env- og objektpegere.
#![allow(clippy::missing_safety_doc)]

mod lucky;
mod solve;

use std::ffi::{c_char, c_void};
use std::slice::{from_raw_parts, from_raw_parts_mut};

// ---------------------------------------------------------------- JNI uden biblioteker

type Env = *mut *const *const c_void;

/// Funktionen på plads `i` i JNI-tabellen.
#[inline(always)]
unsafe fn jni(env: Env, i: usize) -> *const c_void { *(*env).add(i) }

type Obj = *mut c_void;

// Pladser i JNINativeInterface (jni.h). Rækkefølgen er en fast del af JNI.
const GET_ARRAY_LENGTH: usize = 171;
const GET_FLOAT_REGION: usize = 205;
const BUFFER_ADDRESS: usize = 230;
const BUFFER_CAPACITY: usize = 231;
const GET_OBJECT_CLASS: usize = 31;
const GET_METHOD_ID: usize = 33;
const CALL_BOOLEAN_A: usize = 39;
const DELETE_LOCAL_REF: usize = 23;
const EXCEPTION_CHECK: usize = 228;
const JNI_ABORT: i32 = 2;

unsafe fn length(env: Env, a: Obj) -> usize {
    let f: extern "system" fn(Env, Obj) -> i32 = std::mem::transmute(jni(env, GET_ARRAY_LENGTH));
    f(env, a).max(0) as usize
}

/// Typer, et array fra Kotlin kan have, med pladserne for Get- og Release<Type>ArrayElements.
trait Item { const GET: usize; const RELEASE: usize; }
impl Item for u8 { const GET: usize = 184; const RELEASE: usize = 192; }
impl Item for u16 { const GET: usize = 185; const RELEASE: usize = 193; }
impl Item for i32 { const GET: usize = 187; const RELEASE: usize = 195; }
impl Item for f32 { const GET: usize = 189; const RELEASE: usize = 197; }

/// Et array fra Kotlin. Android flytter ikke store arrays, så dér er det uden kopi.
struct Array<T: Item> { env: Env, array: Obj, ptr: *mut T, len: usize, write: bool }
type Ints = Array<i32>;

impl<T: Item> Array<T> {
    unsafe fn open(env: Env, array: Obj, write: bool) -> Option<Array<T>> {
        if array.is_null() { return None; }
        let len = length(env, array);
        let f: extern "system" fn(Env, Obj, *mut u8) -> *mut T = std::mem::transmute(jni(env, T::GET));
        let ptr = f(env, array, std::ptr::null_mut());
        if ptr.is_null() { None } else { Some(Array { env, array, ptr, len, write }) }
    }
    fn get(&self) -> &[T] { unsafe { from_raw_parts(self.ptr, self.len) } }
    fn get_mut(&mut self) -> &mut [T] { unsafe { from_raw_parts_mut(self.ptr, self.len) } }
}

impl<T: Item> Drop for Array<T> {
    fn drop(&mut self) {
        unsafe {
            let f: extern "system" fn(Env, Obj, *mut T, i32) = std::mem::transmute(jni(self.env, T::RELEASE));
            f(self.env, self.array, self.ptr, if self.write { 0 } else { JNI_ABORT });
        }
    }
}

/// Spørger Kotlin (en BooleanSupplier), om svaret stadig skal bruges. Et ja huskes.
pub struct Stop { env: Env, ask: Obj, method: Obj, steps: u32, yes: bool }

impl Stop {
    unsafe fn new(env: Env, ask: Obj) -> Option<Stop> {
        if ask.is_null() { return None; }
        let class: extern "system" fn(Env, Obj) -> Obj = std::mem::transmute(jni(env, GET_OBJECT_CLASS));
        let find: extern "system" fn(Env, Obj, *const c_char, *const c_char) -> Obj = std::mem::transmute(jni(env, GET_METHOD_ID));
        let drop: extern "system" fn(Env, Obj) = std::mem::transmute(jni(env, DELETE_LOCAL_REF));
        let c = class(env, ask);
        let method = find(env, c, c"getAsBoolean".as_ptr(), c"()Z".as_ptr());
        drop(env, c);
        if method.is_null() { None } else { Some(Stop { env, ask, method, steps: 0, yes: false }) }
    }
    fn now(&mut self) -> bool {
        if !self.yes {
            self.yes = unsafe {
                let f: extern "system" fn(Env, Obj, Obj, *const i64) -> u8 = std::mem::transmute(jni(self.env, CALL_BOOLEAN_A));
                let failed: extern "system" fn(Env) -> u8 = std::mem::transmute(jni(self.env, EXCEPTION_CHECK));
                // Efter en fejl i Kotlin må der ikke kaldes igen; Kotlin får fejlen, når vi vender tilbage.
                f(self.env, self.ask, self.method, std::ptr::null()) != 0 || failed(self.env) != 0
            };
        }
        self.yes
    }
    /// Som `now`, men spørger kun af og til, for hvert spørgsmål koster et kald til Kotlin.
    #[inline(always)]
    fn often(&mut self) -> bool {
        self.steps += 1;
        if self.steps & 1023 == 0 { self.now() } else { self.yes }
    }
}

// ---------------------------------------------------------------- det lille billede (SmallImage)

#[inline(always)]
fn split(p: i32) -> (i32, i32, i32) { ((p >> 16) & 255, (p >> 8) & 255, p & 255) }

/// Skalerer ned med F og lægger farverne sammen, så et rektangels middelfarve er fire opslag.
fn shrink<const F: usize>(px: &[i32], width: usize, w: usize, h: usize, sum: [&mut [i32]; 3]) {
    let n = (F * F) as u32;
    let [sr, sg, sb] = sum;
    let k = w + 1;
    let mut acc = vec![[0u32; 3]; w];
    for s in [&mut *sr, &mut *sg, &mut *sb] { s[..k].fill(0); }
    for y in 0..h {
        acc.fill([0; 3]);
        for dy in 0..F {
            let line = &px[(y * F + dy) * width..][..w * F];
            for (a, c) in acc.iter_mut().zip(line.as_chunks::<F>().0) {
                for &p in c {
                    let p = p as u32;
                    a[0] += (p >> 16) & 255; a[1] += (p >> 8) & 255; a[2] += p & 255;
                }
            }
        }
        for (ch, s) in [&mut *sr, &mut *sg, &mut *sb].into_iter().enumerate() {
            let (above, row) = s[y * k..(y + 2) * k].split_at_mut(k);
            row[0] = 0;
            let mut run = 0;
            for ((o, &up), a) in row[1..].iter_mut().zip(&above[1..]).zip(&acc) {
                run += (a[ch] / n) as i32;
                *o = up + run;
            }
        }
    }
}

struct Small<'a> { w: i32, h: i32, sum: [&'a [i32]; 3] }

/// Som Javas Math.round(float): nærmeste hele tal, halve rundes op.
#[inline(always)]
fn round(v: f32) -> i32 {
    let d = v as f64 + 0.5;
    let i = d as i32;
    i.saturating_sub(((i as f64) > d) as i32)
}

impl Small<'_> {
    /// Middelfarven i et rektangel (mindst én pixel, klippet til billedet).
    #[inline(always)]
    fn mean(&self, l: f32, t: f32, r: f32, b: f32) -> [i32; 3] {
        let x0 = round(l).clamp(0, self.w - 1);
        let x1 = round(r).max(x0 + 1).min(self.w);
        let y0 = round(t).clamp(0, self.h - 1);
        let y1 = round(b).max(y0 + 1).min(self.h);
        let k = self.w as usize + 1;
        let (top, low) = (y0 as usize * k, y1 as usize * k);
        let (x, z) = (x0 as usize, x1 as usize);
        let area = ((x1 - x0) * (y1 - y0)) as u32;
        self.sum.map(|s| ((s[low + z] - s[top + z] - s[low + x] + s[top + x]) as u32 / area) as i32)
    }

    #[inline(always)]
    fn light(&self, l: f32, t: f32, r: f32, b: f32) -> i32 {
        let m = self.mean(l, t, r, b);
        (m[0] * 30 + m[1] * 59 + m[2] * 11) / 100
    }

    #[inline(always)]
    fn diff(&self, l: f32, t: f32, r: f32, b: f32, dx: f32, dy: f32) -> i32 {
        let p = self.mean(l, t, r, b);
        let q = self.mean(l + dx, t + dy, r + dx, b + dy);
        ((p[0] - q[0]).abs() + (p[1] - q[1]).abs() + (p[2] - q[2]).abs()) / 3
    }
}

// ---------------------------------------------------------------- hvor godt passer et gitter?

fn pets(s: &Small, cx: f32, cy: f32, k: f32) -> f32 {
    let (hw, hh) = (88.0 * k / 2.0, 105.0 * k / 2.0);
    let (th, gap) = (6.0 * k, 8.0 * k);
    let (ix, iy) = (hw * 0.7, hh * 0.7);
    let mut sum = 0;
    for i in 0..12 {
        let x = cx + ((i % 4) as f32 - 1.5) * 106.0 * k;
        let y = cy + ((i / 4) as f32 - 1.0) * 125.0 * k;
        sum += s.diff(x - hw + k, y - iy, x - hw + k + th, y + iy, -gap, 0.0).min(40)
            + s.diff(x + hw - k - th, y - iy, x + hw - k, y + iy, gap, 0.0).min(40)
            + s.diff(x - ix, y - hh + k, x + ix, y - hh + k + th, 0.0, -gap).min(40)
            + s.diff(x - ix, y + hh - k - th, x + ix, y + hh - k, 0.0, gap).min(40);
    }
    sum as f32 / (4.0 * 12.0)
}

fn bingo(s: &Small, cx: f32, cy: f32, k: f32) -> f32 {
    let (r, a, b, d) = (20.0 * k, 24.0 * k, 28.0 * k, 9.0 * k);
    let mut sum = 0;
    for i in 0..25 {
        let x = cx + (i % 5 - 2) as f32 * 70.0 * k;
        let y = cy + (i / 5 - 2) as f32 * 70.0 * k;
        sum += s.diff(x - b, y - r, x - a, y + r, -d, 0.0).min(40)
            + s.diff(x + a, y - r, x + b, y + r, d, 0.0).min(40)
            + s.diff(x - r, y - b, x + r, y - a, 0.0, -d).min(40)
            + s.diff(x - r, y + a, x + r, y + b, 0.0, d).min(40);
    }
    sum as f32 / (4.0 * 25.0)
}

fn mimic(s: &Small, cx: f32, cy: f32, k: f32) -> f32 {
    const COL: f32 = 61.4;
    const ROW: f32 = 59.0;
    let gx = |i: i32| cx + (i % 7 - 3) as f32 * COL * k;
    let gy = |i: i32| cy + (i / 7 - 3) as f32 * ROW * k + if i % 7 % 2 == 1 { ROW / 2.0 * k } else { 0.0 };
    let edge = |x: f32, y: f32, up: i32| {
        let mut sum = 0.0f32;
        for side in [-1, 1] {
            let m = x + (side * 14) as f32 * k;
            let face = s.light(m - 6.0 * k, y + (up * 20 - 3) as f32 * k, m + 6.0 * k, y + (up * 20 + 3) as f32 * k);
            let line = s.light(m - 6.0 * k, y + (up as f32 * 29.2 - 1.2) * k, m + 6.0 * k, y + (up as f32 * 29.2 + 1.2) * k);
            sum += (face - line).abs().min(60) as f32;
        }
        sum / 2.0
    };
    if gy(0) - 40.0 * k < 0.0 || gy(47) + 60.0 * k > s.h as f32 { return 0.0; }
    let mut sum = 0.0;
    for i in 0..49 { sum += edge(gx(i), gy(i), -1); }
    for c in 0..7 {
        sum -= edge(gx(c), gy(c) - ROW * k, -1);
        sum -= edge(gx(c), gy(42 + c) + ROW * k, 1);
    }
    sum / 49.0
}

fn sweet(s: &Small, cx: f32, cy: f32, k: f32) -> f32 {
    let p = 62.5 * k;
    if cx - 4.0 * p < 0.0 || cx + 3.1 * p > s.w as f32 || cy - 4.0 * p < 0.0 || cy + 3.2 * p > s.h as f32 { return 0.0; }
    let (band, side, bw, seg) = (3.2 * k, 6.5 * k, 1.8 * k, 16.0 * k);
    let mut sum = 0;
    for c in -2..=2 {
        let lx = cx + c as f32 * p;
        for r in 0..6 {
            let y = cy + (r as f32 - 2.5) * p;
            let dark = s.light(lx - band, y - seg, lx + band, y + seg);
            let left = s.light(lx - side - bw, y - seg, lx - side + bw, y + seg);
            let right = s.light(lx + side - bw, y - seg, lx + side + bw, y + seg);
            sum += (left.min(right) - dark).clamp(0, 45);
        }
    }
    for r in -2..=2 {
        let ly = cy + r as f32 * p;
        for c in 0..6 {
            let x = cx + (c as f32 - 2.5) * p;
            let dark = s.light(x - seg, ly - band, x + seg, ly + band);
            let top = s.light(x - seg, ly - side - bw, x + seg, ly - side + bw);
            let bot = s.light(x - seg, ly + side - bw, x + seg, ly + side + bw);
            sum += (top.min(bot) - dark).clamp(0, 45);
        }
    }
    sum as f32 / 60.0
}

/// Guld- og rødprikker i hvert felt (MimicScanner.mimic): gold, red, gold, red ...
fn mimic_faces(s: &Small, cx: f32, cy: f32, k: f32, out: &mut [i32]) {
    for (i, o) in out.as_chunks_mut::<2>().0.iter_mut().take(49).enumerate() {
        let i = i as i32;
        let x0 = cx + (i % 7 - 3) as f32 * 61.4 * k;
        let y0 = cy + (i / 7 - 3) as f32 * 59.0 * k + if i % 7 % 2 == 1 { 59.0 / 2.0 * k } else { 0.0 };
        let (mut gold, mut red) = (0, 0);
        for dy in -9..=9 {
            let y = y0 + (dy * 2 - 14) as f32 * k;
            for dx in -8..=8 {
                let x = x0 + (dx * 3) as f32 * k;
                let [r, g, b] = s.mean(x, y, x + 1.0, y + 1.0);
                gold += (r > 170 && r > b + 60 && r > g + 18) as i32;
                red += (r > 130 && g < 95 && b < 95 && r > g + 55) as i32;
            }
        }
        o[0] = gold; o[1] = red;
    }
}

// ---------------------------------------------------------------- Lucky Puzzle: fuger (Calibrator)

fn is_gap(p: i32) -> bool {
    let (r, g, b) = split(p);
    if !(65..=150).contains(&r) || r <= g || g <= b { return false; }
    let d = r as f32;
    (0.08..=0.21).contains(&((r - g) as f32 / d)) && (0.11..=0.25).contains(&((g - b) as f32 / d)) && (0.21..=0.43).contains(&((r - b) as f32 / d))
}

#[derive(Clone, Copy, Default)]
struct Run { best: i32, cur: i32, miss: i32 }

impl Run {
    #[inline(always)]
    fn step(&mut self, hit: bool, tol: i32) {
        if hit { self.cur += 1 + self.miss; self.miss = 0; self.best = self.best.max(self.cur); }
        else if self.cur > 0 && self.miss < tol { self.miss += 1; }
        else { self.cur = 0; self.miss = 0; }
    }
}

/// Længste fuge i hver kolonne og række. Billedet læses én gang, række for række.
fn gap_runs(px: &[i32], w: usize, tol: i32, cols: &mut [i32], rows: &mut [i32]) {
    let mut col = vec![Run::default(); w];
    for (line, out) in px.chunks_exact(w).zip(rows) {
        let mut row = Run::default();
        for (&p, c) in line.iter().zip(&mut col) {
            let hit = is_gap(p);
            row.step(hit, tol);
            c.step(hit, tol);
        }
        *out = row.best;
    }
    for (o, c) in cols.iter_mut().zip(&col) { *o = c.best; }
}

// ---------------------------------------------------------------- Find a Hero: kort på bordet

fn is_table(p: i32) -> bool {
    let (r, g, b) = split(p);
    r > 120 && g * 100 >= r * 84 && g * 100 <= r * 95 && b * 100 >= r * 68 && b * 100 <= r * 85
}

/// Kortstore ting, der ikke er bord, som l,t,r,b i `out`. None: der er slet ikke noget bord. Err: for mange.
fn boxes(px: &[i32], w: usize, h: usize, area: [usize; 4], wide: (i32, i32), out: &mut [i32]) -> i32 {
    let [x0, y0, x1, y1] = area;
    let (bw, bh) = (x1 - x0, y1 - y0);
    let mut seen = Vec::with_capacity(bw * bh);
    for y in y0..y1 { seen.extend(px[y * w + x0..y * w + x1].iter().map(|&p| is_table(p))); }
    let table = seen.iter().filter(|&&t| t).count();
    if (table as f32) < (w * h) as f32 * 0.03 { return -1; }
    let mut stack: Vec<u32> = Vec::with_capacity(4096);
    let mut found = 0;
    for start in 0..seen.len() {
        if seen[start] { continue; }
        let (mut l, mut t, mut r, mut b) = (bw, bh, 0, 0);
        seen[start] = true;
        stack.push(start as u32);
        while let Some(i) = stack.pop() {
            let i = i as usize;
            let (x, y) = (i % bw, i / bw);
            l = l.min(x); r = r.max(x); t = t.min(y); b = b.max(y);
            let mut go = |j: usize| if !seen[j] { seen[j] = true; stack.push(j as u32); };
            if x > 0 { go(i - 1); }
            if x < bw - 1 { go(i + 1); }
            if y > 0 { go(i - bw); }
            if y < bh - 1 { go(i + bw); }
        }
        let (cw, ch) = ((r - l + 1) as i32, (b - t + 1) as i32);
        if cw >= wide.0 && cw <= wide.1 && ch * 100 >= cw * 112 && ch * 100 <= cw * 155 {
            let Some(o) = out.get_mut(found * 4..found * 4 + 4) else { return -2 };
            o.copy_from_slice(&[l as i32, t as i32, r as i32, b as i32]);
            found += 1;
        }
    }
    found as i32
}

// ---------------------------------------------------------------- kald fra Kotlin (game/Native.kt)

/// Loftet gør, at ingen størrelse, der regnes ud fra w og h, kan løbe over på 32-bit-telefoner.
fn area(w: i32, h: i32) -> Option<usize> {
    const MAX: i64 = 1 << 28;
    let size = w as i64 * h as i64;
    if w <= 0 || h <= 0 || size > MAX { None } else { Some(size as usize) }
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_shrink(
    env: Env, _: Obj, argb: Obj, width: i32, height: i32, factor: i32, r: Obj, g: Obj, b: Obj,
) -> u8 {
    let run = || {
        let size = area(width, height)?;
        if !(1..=8).contains(&factor) { return None; }
        let (w, h) = ((width / factor) as usize, (height / factor) as usize);
        let need = (w + 1).checked_mul(h + 1)?;
        let px = Ints::open(env, argb, false)?;
        let (mut r, mut g, mut b) = (Ints::open(env, r, true)?, Ints::open(env, g, true)?, Ints::open(env, b, true)?);
        if w == 0 || h == 0 || px.len < size || r.len < need || g.len < need || b.len < need { return None; }
        let sum = [r.get_mut(), g.get_mut(), b.get_mut()];
        let (px, width) = (px.get(), width as usize);
        match factor {
            1 => shrink::<1>(px, width, w, h, sum), 2 => shrink::<2>(px, width, w, h, sum),
            3 => shrink::<3>(px, width, w, h, sum), 4 => shrink::<4>(px, width, w, h, sum),
            5 => shrink::<5>(px, width, w, h, sum), 6 => shrink::<6>(px, width, w, h, sum),
            7 => shrink::<7>(px, width, w, h, sum), _ => shrink::<8>(px, width, w, h, sum),
        }
        Some(())
    };
    run().is_some() as u8
}

/// Nummeret på det første gitter, der passer bedst og bedre end `above`. -1: intet gør. -2: forkerte størrelser.
#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_best(
    env: Env, _: Obj, kind: i32, r: Obj, g: Obj, b: Obj, w: i32, h: i32, grids: Obj, n: i32, above: f32,
) -> i32 {
    let run = || {
        area(w, h)?;
        let need = (w as usize + 1) * (h as usize + 1);
        let fit = match kind { 0 => pets, 1 => bingo, 2 => mimic, 3 => sweet, _ => return None };
        let (r, g, b) = (Ints::open(env, r, false)?, Ints::open(env, g, false)?, Ints::open(env, b, false)?);
        if n < 0 || grids.is_null() || length(env, grids) / 3 < n as usize || r.len < need || g.len < need || b.len < need { return None; }
        let mut at = vec![0f32; n as usize * 3];
        let f: extern "system" fn(Env, Obj, i32, i32, *mut f32) = std::mem::transmute(jni(env, GET_FLOAT_REGION));
        f(env, grids, 0, n * 3, at.as_mut_ptr());
        let s = Small { w, h, sum: [&r.get()[..need], &g.get()[..need], &b.get()[..need]] };
        let (mut top, mut best) = (above, -1);
        for (i, c) in at.as_chunks::<3>().0.iter().enumerate() {
            let v = fit(&s, c[0], c[1], c[2]);
            if v > top { top = v; best = i as i32; }
        }
        Some(best)
    };
    run().unwrap_or(-2)
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_gapRuns(
    env: Env, _: Obj, argb: Obj, w: i32, h: i32, tol: i32, cols: Obj, rows: Obj,
) -> u8 {
    let run = || {
        let size = area(w, h)?;
        let px = Ints::open(env, argb, false)?;
        let (mut c, mut r) = (Ints::open(env, cols, true)?, Ints::open(env, rows, true)?);
        if px.len < size || c.len != w as usize || r.len != h as usize { return None; }
        gap_runs(&px.get()[..size], w as usize, tol, c.get_mut(), r.get_mut());
        Some(())
    };
    run().is_some() as u8
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_boxes(
    env: Env, _: Obj, argb: Obj, w: i32, h: i32, x0: i32, y0: i32, x1: i32, y1: i32, min_w: i32, max_w: i32, out: Obj,
) -> i32 {
    let run = || {
        let size = area(w, h)?;
        let px = Ints::open(env, argb, false)?;
        let mut out = Ints::open(env, out, true)?;
        if px.len < size || x0 < 0 || y0 < 0 || x1 <= x0 || y1 <= y0 || x1 > w || y1 > h { return None; }
        Some(boxes(px.get(), w as usize, h as usize, [x0, y0, x1, y1].map(|v| v as usize), (min_w, max_w), out.get_mut()))
    };
    run().unwrap_or(-2)
}

/// Et optaget billede (RGBA i hukommelsen, evt. med luft efter hver række) til ARGB-tal.
#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_frame(
    env: Env, _: Obj, buffer: Obj, stride: i32, w: i32, h: i32, argb: Obj,
) -> u8 {
    let run = || {
        let size = area(w, h)?;
        if buffer.is_null() || (stride as i64) < w as i64 * 4 { return None; }
        let address: extern "system" fn(Env, Obj) -> *const u8 = std::mem::transmute(jni(env, BUFFER_ADDRESS));
        let capacity: extern "system" fn(Env, Obj) -> i64 = std::mem::transmute(jni(env, BUFFER_CAPACITY));
        let (ptr, cap) = (address(env, buffer), capacity(env, buffer));
        let (stride, w, h) = (stride as usize, w as usize, h as usize);
        if ptr.is_null() || cap < stride as i64 * (h as i64 - 1) + w as i64 * 4 { return None; }
        let mut out = Ints::open(env, argb, true)?;
        if out.len < size { return None; }
        for (y, line) in out.get_mut()[..size].chunks_exact_mut(w).enumerate() {
            let src = from_raw_parts(ptr.add(y * stride), w * 4);
            for (o, p) in line.iter_mut().zip(src.as_chunks::<4>().0) { *o = i32::from_be_bytes([p[3], p[0], p[1], p[2]]); }
        }
        Some(())
    };
    run().is_some() as u8
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_mimicFaces(
    env: Env, _: Obj, r: Obj, g: Obj, b: Obj, w: i32, h: i32, cx: f32, cy: f32, k: f32, out: Obj,
) -> u8 {
    let run = || {
        area(w, h)?;
        let need = (w as usize + 1) * (h as usize + 1);
        let (r, g, b) = (Ints::open(env, r, false)?, Ints::open(env, g, false)?, Ints::open(env, b, false)?);
        let mut out = Ints::open(env, out, true)?;
        if r.len < need || g.len < need || b.len < need || out.len != 98 { return None; }
        mimic_faces(&Small { w, h, sum: [&r.get()[..need], &g.get()[..need], &b.get()[..need]] }, cx, cy, k, out.get_mut());
        Some(())
    };
    run().is_some() as u8
}

/// Et skærmbillede direkte fra Androids egen hukommelse, uden Bitmap imellem.
/// false: billedet har et andet format eller må ikke læses herfra; så bruges den almindelige vej.
#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_picture(
    env: Env, _: Obj, buffer: Obj, w: i32, h: i32, argb: Obj,
) -> u8 {
    let run = || {
        let size = area(w, h)?;
        if buffer.is_null() { return None; }
        let mut out = Ints::open(env, argb, true)?;
        if out.len < size { return None; }
        hardware::read(env, buffer, w as usize, h as usize, &mut out.get_mut()[..size])
    };
    run().is_some() as u8
}

#[cfg(target_os = "android")]
mod hardware {
    use super::{Env, Obj};
    use std::ffi::c_void;

    /// AHardwareBuffer_Desc (android/hardware_buffer.h).
    #[repr(C)]
    #[derive(Default)]
    struct Desc { width: u32, height: u32, layers: u32, format: u32, usage: u64, stride: u32, rfu0: u32, rfu1: u64 }
    const RGBA: u32 = 1;
    const RGBX: u32 = 2;
    const CPU_READ_MASK: u64 = 15;
    const CPU_READ_OFTEN: u64 = 3;

    #[link(name = "android")]
    extern "C" {
        fn AHardwareBuffer_fromHardwareBuffer(env: Env, buffer: Obj) -> *mut c_void;
        fn AHardwareBuffer_describe(b: *const c_void, out: *mut Desc);
        fn AHardwareBuffer_lock(b: *mut c_void, usage: u64, fence: i32, rect: *const c_void, out: *mut *mut c_void) -> i32;
        fn AHardwareBuffer_unlock(b: *mut c_void, fence: *mut i32) -> i32;
    }

    pub unsafe fn read(env: Env, buffer: Obj, w: usize, h: usize, out: &mut [i32]) -> Option<()> {
        let b = AHardwareBuffer_fromHardwareBuffer(env, buffer);
        if b.is_null() { return None; }
        let mut d = Desc::default();
        AHardwareBuffer_describe(b, &mut d);
        let stride = d.stride as usize;
        // Uden CPU_READ_OFTEN ligger billedet i langsom hukommelse, og så er grafikkortets kopi hurtigere.
        if d.width as usize != w || d.height as usize != h || stride < w || !(d.format == RGBA || d.format == RGBX)
            || d.usage & CPU_READ_MASK != CPU_READ_OFTEN { return None; }
        let solid = if d.format == RGBX { 0xff00_0000 } else { 0 };   // X-byten er ubrugt og kan være alt
        let mut p = std::ptr::null_mut();
        if AHardwareBuffer_lock(b, CPU_READ_OFTEN, -1, std::ptr::null(), &mut p) != 0 { return None; }
        if !p.is_null() {
            for (y, line) in out.chunks_exact_mut(w).enumerate() {
                let src = std::slice::from_raw_parts((p as *const u32).add(y * stride), w);
                for (o, &v) in line.iter_mut().zip(src) { *o = (v & 0xff00ff00 | solid | (v & 255) << 16 | (v >> 16) & 255) as i32; }
            }
        }
        AHardwareBuffer_unlock(b, std::ptr::null_mut());
        if p.is_null() { None } else { Some(()) }
    }
}

#[cfg(not(target_os = "android"))]
mod hardware {
    pub unsafe fn read(_: super::Env, _: super::Obj, _: usize, _: usize, _: &mut [i32]) -> Option<()> { None }
}

// Beregningerne (solve.rs). 1: svar i `out`. 0: intet svar. -2: forkerte størrelser.

#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_bingo(
    env: Env, _: Obj, lines: Obj, free: i32, left: i32, chest: u8, stop: Obj, out: Obj,
) -> i32 {
    let run = || {
        let mut stop = Stop::new(env, stop)?;
        let lines = Ints::open(env, lines, false)?;
        let mut out = Ints::open(env, out, true)?;
        if !(1..=21).contains(&free) || !(1..=free).contains(&left) || out.len != free as usize { return None; }
        Some(solve::bingo(lines.get(), free as u32, left as u32, chest != 0, &mut stop, out.get_mut()) as i32)
    };
    run().unwrap_or(-2)
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_mimic(
    env: Env, _: Obj, open: i64, at: i32, bombs: i32, trust: u8, stop: Obj, out: Obj,
) -> i32 {
    let run = || {
        let mut stop = Stop::new(env, stop)?;
        let mut out = Ints::open(env, out, true)?;
        if !(0..49).contains(&at) || open < 0 || open >> 49 != 0 || !(-99..=49).contains(&bombs) || out.len != 7 { return None; }
        let Some(a) = solve::mimic(open as u64, at as u32, bombs, trust != 0, &mut stop) else { return Some(0) };
        out.get_mut().copy_from_slice(&[a.cell, a.area as i32, a.chance.to_bits() as i32, a.bombs, a.walls as i32, (a.walls >> 32) as i32, a.usual as i32]);
        Some(1)
    };
    run().unwrap_or(-2)
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_sweet(
    env: Env, _: Obj, groups: Obj, gates: i64, golds: i64, fav: i32, gold_first: u8, budget: i32, cross: u8, out: Obj,
) -> i32 {
    let run = || {
        let g = Ints::open(env, groups, false)?;
        let mut out = Ints::open(env, out, true)?;
        if g.len != 12 || out.len != 5 || g.get().iter().any(|v| !(0..6).contains(v)) || (gates | golds) >> 36 != 0 || gates & golds != 0 { return None; }
        // -1 = ingen favorit; ellers skal den være et af guldfelterne.
        let fav = match fav { -1 => 36, 0..=35 if golds >> fav & 1 != 0 => fav as u32, _ => return None };
        out.get_mut().copy_from_slice(&solve::sweet(g.get(), gates as u64, golds as u64, fav, gold_first != 0, budget, cross != 0));
        Some(1)
    };
    run().unwrap_or(-2)
}

// Lucky Puzzle (lucky.rs)

#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_luckyRead(
    env: Env, _: Obj, argb: Obj, w: i32, h: i32, tiles: Obj, trays: Obj, out: Obj,
) -> u8 {
    let run = || {
        let size = area(w, h)?;
        let px = Ints::open(env, argb, false)?;
        let tiles = Ints::open(env, tiles, false)?;
        let trays = Array::<f32>::open(env, trays, false)?;
        let mut out = Ints::open(env, out, true)?;
        if px.len < size || tiles.len != 100 || trays.len != 10 || out.len != 28 { return None; }
        lucky::read(&lucky::Picture { px: &px.get()[..size], w, h }, tiles.get(), trays.get(), out.get_mut());
        Some(())
    };
    run().is_some() as u8
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_luckyTable(
    env: Env, _: Obj, data: Obj, size: i32, masks: Obj, values: Obj,
) -> u8 {
    let run = || {
        let data = Array::<u8>::open(env, data, false)?;
        let mut masks = Ints::open(env, masks, true)?;
        let mut values = Array::<u16>::open(env, values, true)?;
        if size < 0 || values.len != masks.len * 5 { return None; }
        lucky::table(data.get().get(..size as usize)?, masks.get_mut(), values.get_mut())
    };
    run().is_some() as u8
}

#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_luckyEndgame(
    env: Env, _: Obj, moves: Obj, n: i32, lines: Obj, flip: Obj, base: i32, target: i32, stored: i32,
    line_bonus: f32, tile_bonus: f32, dot_cost: f32, out: Obj,
) -> u8 {
    let run = || {
        let moves = Ints::open(env, moves, false)?;
        let lines = Ints::open(env, lines, false)?;
        let flip = Array::<f32>::open(env, flip, false)?;
        let mut out = Array::<f32>::open(env, out, true)?;
        let states = out.len / 5;
        if n < 0 || out.len != states * 5 || !states.is_power_of_two() || !(0..=25).contains(&base) || flip.len != 26
            || base as u32 + states.trailing_zeros() != 25 { return None; }
        let moves = moves.get().get(..(n as usize).checked_mul(3)?)?;
        let inside = |v: i32| v >= 0 && (v as usize) < states;
        if moves.as_chunks::<3>().0.iter().any(|m| !(0..5).contains(&m[0]) || !inside(m[1]) || !inside(m[2])) { return None; }
        lucky::endgame(moves, lines.get(), flip.get(), &lucky::Goal { base, target, stored, line_bonus, tile_bonus, dot_cost }, out.get_mut());
        Some(())
    };
    run().is_some() as u8
}
