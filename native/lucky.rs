//! Lucky Puzzle: aflæsning (Detector.kt), værditabellen og slutspillet (LuckyTable.kt). Reglerne er forklaret dér, og
//! hvert tal skal være præcis det samme her (NativeTest sammenligner dem).

use super::image::split;

pub struct Picture<'a> { pub px: &'a [i32], pub w: i32, pub h: i32 }

impl Picture<'_> {
    #[inline(always)]
    fn row(&self, y: i32, x0: i32, x1: i32) -> &[i32] {
        let at = y as usize * self.w as usize;
        &self.px[at + x0 as usize..at + x1 as usize]
    }
}

/// Et udsnit inden for billedet: x0, y0, x1, y1.
type Area = [i32; 4];

/// `tiles`: 25 felters udsnit. `trays`: aktuel blok og Hold som l, t, r, b, inset.
/// `out`: 25 klasser (2 forhåndsvisning, 1 vendt, 0 uvendt), aktuel form, form i Hold (-1 ingen), ukendt Hold (1/0).
pub fn read(p: &Picture, tiles: &[i32], trays: &[f32], out: &mut [i32]) {
    for (t, o) in tiles.as_chunks::<4>().0.iter().zip(out.iter_mut()) { *o = classify(p, t); }
    let hold = inner(p, &trays[5..]);
    out[25] = shape(p, inner(p, trays));
    out[26] = shape(p, hold);
    out[27] = (out[26] < 0 && teal_fraction(p, hold) >= 0.03) as i32;
}

fn inner(p: &Picture, b: &[f32]) -> Area {
    let (ix, iy) = ((b[2] - b[0]) * b[4], (b[3] - b[1]) * b[4]);
    [((b[0] + ix) as i32).max(0), ((b[1] + iy) as i32).max(0), ((b[2] - ix) as i32).min(p.w), ((b[3] - iy) as i32).min(p.h)]
}

fn classify(p: &Picture, t: &[i32]) -> i32 {
    let (x0, y0, x1, y1) = (t[0].max(0), t[1].max(0), t[2].min(p.w), t[3].min(p.h));
    if x1 <= x0 || y1 <= y0 { return 0; }
    let (mut brown, mut green, mut mark, mut white) = (0, 0, 0, 0);
    for y in y0..y1 {
        for &c in p.row(y, x0, x1) {
            let (r, g, b) = split(c);
            if r >= g && g >= b && r > 0 {
                let d = r as f32;
                brown += ((0.17..=0.36).contains(&((r - g) as f32 / d)) && (0.12..=0.32).contains(&((g - b) as f32 / d))
                    && (0.35..=0.62).contains(&((r - b) as f32 / d))) as i32;
            }
            green += (g > r && (g - r) as f32 / g as f32 >= 0.30 && g as f32 >= b as f32 - 0.05 * g as f32) as i32;
            if b > 0 {
                let d = b as f32;
                mark += ((b - r) as f32 / d >= 0.10 && (0.08..=0.27).contains(&((b - g) as f32 / d))
                    && (r - g).abs() as f32 / d <= 0.10 && (b - r.min(g).min(b)) as f32 / d <= 0.30) as i32;
            }
            white += (r.min(g).min(b) > 200) as i32;
        }
    }
    let n = ((x1 - x0) * (y1 - y0)) as f32;
    let (green, brown, mark, white) = (green as f32 / n, brown as f32 / n, mark as f32 / n, white as f32 / n);
    if green >= 0.50 { 2 } else if brown >= 0.45 || mark >= 0.50 || (mark >= 0.15 && white >= 0.20) { 0 } else { 1 }
}

#[inline(always)]
fn is_teal(c: i32) -> bool {
    let (r, g, b) = split(c);
    g - r > 35 && b - r > 30 && g > 90 && b - g < 12
}

fn is_unknown(c: i32) -> bool {
    let (r, g, b) = split(c);
    !(150..=600).contains(&(r + g + b))
}

fn teal_fraction(p: &Picture, [x0, y0, x1, y1]: Area) -> f32 {
    if x1 <= x0 || y1 <= y0 { return 0.0; }
    let n: usize = (y0..y1).map(|y| p.row(y, x0, x1).iter().filter(|&&c| is_teal(c)).count()).sum();
    n as f32 / ((x1 - x0) * (y1 - y0)) as f32
}

/// Kolonner, rækker og celler (bit række * 3 + kolonne) i samme rækkefølge som Shape.
const SHAPES: [(i32, i32, u32); 5] = [(3, 1, 0b111), (2, 2, 0b001_011), (2, 2, 0b011_011), (3, 2, 0b010_111), (3, 3, 0b010_111_010)];

fn shape(p: &Picture, [x0, y0, x1, y1]: Area) -> i32 {
    if x1 <= x0 || y1 <= y0 || x1 - x0 < 6 || y1 - y0 < 6 { return -1; }
    let mut cols = vec![0i32; (x1 - x0) as usize];
    let mut rows = vec![0i32; (y1 - y0) as usize];
    for (y, row) in (y0..y1).zip(&mut rows) {
        for (&c, col) in p.row(y, x0, x1).iter().zip(&mut cols) { let hit = is_teal(c) as i32; *col += hit; *row += hit; }
    }
    let n: i32 = rows.iter().sum();
    let span = |hits: &[i32]| {
        let least = (hits.iter().max().unwrap() / 4).max(2);
        Some((hits.iter().position(|&v| v >= least)? as i32, hits.iter().rposition(|&v| v >= least)? as i32))
    };
    let (Some((cx0, cx1)), Some((ry0, ry1))) = (span(&cols), span(&rows)) else { return -1 };
    let (bw, bh) = ((cx1 - cx0 + 1) as f32, (ry1 - ry0 + 1) as f32);
    let side = (x1 - x0).min(y1 - y0) as f32;
    if bw < side * 0.15 || bh < side * 0.08 || (n as f32) < bw * bh * 0.3 { return -1; }

    let (mut best, mut top, mut second) = (-1, 0f32, 0f32);
    for (i, &(cols, rows, cells)) in SHAPES.iter().enumerate() {
        let (cw, ch) = (bw / cols as f32, bh / rows as f32);
        if cw.max(ch) / cw.min(ch) > 1.4 { continue; }
        let mut score = 0f32;
        for r in 0..rows { for c in 0..cols {
            let (mut teal, mut known, mut all) = (0, 0, 0);
            let sx = (x0 + cx0) as f32 + c as f32 * cw;
            let sy = (y0 + ry0) as f32 + r as f32 * ch;
            let (xa, xb) = ((sx + cw * 0.2) as i32, (sx + cw * 0.8) as i32);
            if xb > xa {
                for y in (sy + ch * 0.2) as i32..(sy + ch * 0.8) as i32 {
                    for &v in p.row(y, xa, xb) {
                        all += 1;
                        if is_unknown(v) { continue; }
                        known += 1;
                        teal += is_teal(v) as i32;
                    }
                }
            }
            let part = if known == 0 || known * 10 < all * 4 { 0.5 } else { teal as f32 / known as f32 };
            score += if cells >> (r * 3 + c) & 1 != 0 { part } else { 1.0 - part };
        } }
        score /= (rows * cols) as f32;
        if score > top { second = top; top = score; best = i as i32; } else if score > second { second = score; }
    }
    if top >= 0.7 && top - second >= 0.05 { best } else { -1 }
}

/// Filens indhold efter hovedet: masker som varint-forskelle, så værdier som u16 (big endian). None: filen passer ikke.
pub fn table(data: &[u8], masks: &mut [i32], values: &mut [u16]) -> Option<()> {
    let mut at = 0;
    let mut mask = 0i32;
    for m in masks {
        let (mut v, mut shift) = (0i32, 0);
        loop {
            let b = *data.get(at)?;
            at += 1;
            v |= ((b & 0x7f) as i32) << shift;
            if b < 0x80 { break; }
            shift += 7;
            if shift > 28 { return None; }
        }
        mask = mask.wrapping_add(v);
        *m = mask;
    }
    let rest = &data[at..];
    if rest.len() < values.len() * 2 { return None; }
    for (v, b) in values.iter_mut().zip(rest.as_chunks::<2>().0) { *v = u16::from_be_bytes([b[0], b[1]]); }
    Some(())
}

pub struct Goal { pub base: i32, pub target: i32, pub stored: i32, pub line_bonus: f32, pub tile_bonus: f32, pub dot_cost: f32 }

/// `moves`: form, nye felter og prikkens felt for hver placering, ordnet efter form. `flip`: prisen for Flip All ved hvert
/// antal vendte felter. `out`: fem værdier (én pr. form i Hold) for hvert bræt.
///
/// Regner med otte tal pr. bræt (tre er fyld), for det passer til processorens regneenheder, og uden valg i den inderste
/// løkke: et træk uden nye felter peger på brættet selv, som er sat til det størst mulige og derfor aldrig vinder.
pub fn endgame(moves: &[i32], lines: &[i32], flip: &[f32], goal: &Goal, out: &mut [f32]) {
    let (out, _) = out.as_chunks_mut::<5>();
    let mut w = vec![[0f32; 8]; out.len()];
    let mut shapes: [Vec<(u32, u32)>; 5] = Default::default();
    for m in moves.as_chunks::<3>().0 {
        let v = (m[1] as u32, m[2] as u32);
        // Ved kanten og på vendte felter giver flere tryk præcis det samme.
        let list = &mut shapes[m[0] as usize];
        if !list.contains(&v) { list.push(v); }
    }
    let costs = [1.0, 1.0 + goal.dot_cost];
    for k in (0..w.len()).rev() {
        let count = goal.base + k.count_ones() as i32;
        if count >= goal.target {
            let full = lines.iter().filter(|&&l| l & k as i32 == l).count();
            w[k] = [-goal.line_bonus * full as f32 - goal.tile_bonus * (count - goal.target) as f32; 8];
        } else if count > goal.stored {
            w[k] = [f32::MAX; 8];
            let mut best = [[f32::MAX; 8]; 5];
            for (list, best) in shapes.iter().zip(&mut best) {
                let mut b = *best;
                for &(cells, dot) in list {
                    let cost = costs[(dot == 0 || dot & k as u32 != 0) as usize];
                    let after = &w[k | cells as usize];
                    for h in 0..8 { let v = cost + after[h]; b[h] = if v < b[h] { v } else { b[h] }; }
                }
                *best = b;
            }
            let flip = flip[count as usize];
            for h in 0..5 {
                let mut sum = 0f32;
                for c in 0..5 { sum += best[c][h].min(best[h][c]).min(flip); }
                w[k][h] = sum / 5.0;
            }
        }
        out[k].copy_from_slice(&w[k][..5]);
    }
}
