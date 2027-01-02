//! Finder fuger (Lucky Puzzle, Calibrator.kt) og kort på bordet (Find a Hero, HeroScanner.kt).

use super::image::split;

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
pub fn gap_runs(px: &[i32], w: usize, tol: i32, cols: &mut [i32], rows: &mut [i32]) {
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

fn is_table(p: i32) -> bool {
    let (r, g, b) = split(p);
    r > 120 && g * 100 >= r * 84 && g * 100 <= r * 95 && b * 100 >= r * 68 && b * 100 <= r * 85
}

/// Kortstore ting, der ikke er bord, som l,t,r,b i `out`. None: der er slet ikke noget bord. Err: for mange.
pub fn boxes(px: &[i32], w: usize, h: usize, area: [usize; 4], wide: (i32, i32), out: &mut [i32]) -> i32 {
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
