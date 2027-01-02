//! Beregningen fra Bingo.kt. Reglerne er forklaret dér.
//! Rækkefølgen af alle valg skal være den samme som i Kotlin, ellers bliver rådene forskellige (NativeTest sammenligner dem).

use super::java::Stop;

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
