//! Et skærmbillede direkte fra Androids egen hukommelse. Bruges kun på Android.

use super::java::{Env, Obj};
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
