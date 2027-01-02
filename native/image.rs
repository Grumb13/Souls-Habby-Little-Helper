//! Det lille billede (SmallImage.kt): middelfarver i rektangler med fire opslag.

#[inline(always)]
pub fn split(p: i32) -> (i32, i32, i32) { ((p >> 16) & 255, (p >> 8) & 255, p & 255) }

/// Skalerer ned med F og lægger farverne sammen, så et rektangels middelfarve er fire opslag.
pub fn shrink<const F: usize>(px: &[i32], width: usize, w: usize, h: usize, sum: [&mut [i32]; 3]) {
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

pub struct Small<'a> { pub w: i32, pub h: i32, pub sum: [&'a [i32]; 3] }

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
    pub fn mean(&self, l: f32, t: f32, r: f32, b: f32) -> [i32; 3] {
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
    pub fn light(&self, l: f32, t: f32, r: f32, b: f32) -> i32 {
        let m = self.mean(l, t, r, b);
        (m[0] * 30 + m[1] * 59 + m[2] * 11) / 100
    }

    #[inline(always)]
    pub fn diff(&self, l: f32, t: f32, r: f32, b: f32, dx: f32, dy: f32) -> i32 {
        let p = self.mean(l, t, r, b);
        let q = self.mean(l + dx, t + dy, r + dx, b + dy);
        ((p[0] - q[0]).abs() + (p[1] - q[1]).abs() + (p[2] - q[2]).abs()) / 3
    }
}
