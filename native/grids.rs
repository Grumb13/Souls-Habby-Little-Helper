//! Hvor godt passer et gitter på billedet? (Calibrator.kt og MimicScanner.kt)

use super::image::Small;

pub fn pets(s: &Small, cx: f32, cy: f32, k: f32) -> f32 {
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

pub fn bingo(s: &Small, cx: f32, cy: f32, k: f32) -> f32 {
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

pub fn mimic(s: &Small, cx: f32, cy: f32, k: f32) -> f32 {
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

pub fn sweet(s: &Small, cx: f32, cy: f32, k: f32) -> f32 {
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
pub fn mimic_faces(s: &Small, cx: f32, cy: f32, k: f32, out: &mut [i32]) {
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
