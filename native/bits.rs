//! Små hjælpere til beregningerne: felterne i en bitmaske og et hurtigt opslag.

use std::collections::HashMap;
use std::hash::{BuildHasherDefault, Hasher};

/// Hurtig nøgle til opslag på ét tal; standarden er lavet til fjendtlige nøgler.
#[derive(Default)]
pub struct Mix(u64);
impl Hasher for Mix {
    fn finish(&self) -> u64 { self.0 }
    fn write(&mut self, _: &[u8]) { unreachable!() }
    fn write_u64(&mut self, v: u64) { let h = v.wrapping_mul(0x9E37_79B9_7F4A_7C15); self.0 = h ^ (h >> 32); }
}
pub type Map<V> = HashMap<u64, V, BuildHasherDefault<Mix>>;

pub struct Bits(pub u64);
impl Iterator for Bits {
    type Item = u32;
    #[inline(always)]
    fn next(&mut self) -> Option<u32> {
        if self.0 == 0 { return None; }
        let i = self.0.trailing_zeros();
        self.0 &= self.0 - 1;
        Some(i)
    }
}
