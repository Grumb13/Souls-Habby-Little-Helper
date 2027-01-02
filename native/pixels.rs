//! De tunge løkker fra game/*.kt. Kotlin beslutter alt; her regnes der kun. Denne fil tager imod kaldene
//! (game/Native.kt), tjekker størrelserne og sender videre til de andre filer.
//! Hvert tal skal være præcis det samme som i Kotlin-udgaven (NativeTest sammenligner dem).
//! Intet gemmes mellem kald, og alle størrelser tjekkes, før der læses.

// JNI-funktionerne kaldes kun af Java-maskinen, som giver gyldige env- og objektpegere.
#![allow(clippy::missing_safety_doc)]

mod bingo;
mod bits;
mod find;
mod grids;
#[cfg(target_os = "android")]
mod hardware;
mod image;
mod java;
mod lucky;
mod mimic;
mod mimic_board;
mod mimic_search;
mod sweet;

use image::{shrink, Small};
use java::{jni, length, Array, Env, Ints, Obj, Stop, BUFFER_ADDRESS, BUFFER_CAPACITY, GET_FLOAT_REGION};
use std::slice::from_raw_parts;

#[cfg(not(target_os = "android"))]
mod hardware {
    pub unsafe fn read(_: super::Env, _: super::Obj, _: usize, _: usize, _: &mut [i32]) -> Option<()> { None }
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
        let fit = match kind { 0 => grids::pets, 1 => grids::bingo, 2 => grids::mimic, 3 => grids::sweet, _ => return None };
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
        find::gap_runs(&px.get()[..size], w as usize, tol, c.get_mut(), r.get_mut());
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
        Some(find::boxes(px.get(), w as usize, h as usize, [x0, y0, x1, y1].map(|v| v as usize), (min_w, max_w), out.get_mut()))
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
        grids::mimic_faces(&Small { w, h, sum: [&r.get()[..need], &g.get()[..need], &b.get()[..need]] }, cx, cy, k, out.get_mut());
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

// Beregningerne (bingo.rs, mimic.rs og sweet.rs). 1: svar i `out`. 0: intet svar. -2: forkerte størrelser.

#[no_mangle]
pub unsafe extern "system" fn Java_dev_grumb13_soulshelper_game_Native_bingo(
    env: Env, _: Obj, lines: Obj, free: i32, left: i32, chest: u8, stop: Obj, out: Obj,
) -> i32 {
    let run = || {
        let mut stop = Stop::new(env, stop)?;
        let lines = Ints::open(env, lines, false)?;
        let mut out = Ints::open(env, out, true)?;
        if !(1..=21).contains(&free) || !(1..=free).contains(&left) || out.len != free as usize { return None; }
        Some(bingo::bingo(lines.get(), free as u32, left as u32, chest != 0, &mut stop, out.get_mut()) as i32)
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
        let Some(a) = mimic::mimic(open as u64, at as u32, bombs, trust != 0, &mut stop) else { return Some(0) };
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
        out.get_mut().copy_from_slice(&sweet::sweet(g.get(), gates as u64, golds as u64, fav, gold_first != 0, budget, cross != 0));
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
