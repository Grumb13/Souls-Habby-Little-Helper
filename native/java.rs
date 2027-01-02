//! JNI uden biblioteker: arrays fra Kotlin og spørgsmålet, om svaret stadig skal bruges.

use std::ffi::{c_char, c_void};
use std::slice::{from_raw_parts, from_raw_parts_mut};

pub type Env = *mut *const *const c_void;

/// Funktionen på plads `i` i JNI-tabellen.
#[inline(always)]
pub unsafe fn jni(env: Env, i: usize) -> *const c_void { *(*env).add(i) }

pub type Obj = *mut c_void;

// Pladser i JNINativeInterface (jni.h). Rækkefølgen er en fast del af JNI.
const GET_ARRAY_LENGTH: usize = 171;
pub const GET_FLOAT_REGION: usize = 205;
pub const BUFFER_ADDRESS: usize = 230;
pub const BUFFER_CAPACITY: usize = 231;
const GET_OBJECT_CLASS: usize = 31;
const GET_METHOD_ID: usize = 33;
const CALL_BOOLEAN_A: usize = 39;
const DELETE_LOCAL_REF: usize = 23;
const EXCEPTION_CHECK: usize = 228;
const JNI_ABORT: i32 = 2;

pub unsafe fn length(env: Env, a: Obj) -> usize {
    let f: extern "system" fn(Env, Obj) -> i32 = std::mem::transmute(jni(env, GET_ARRAY_LENGTH));
    f(env, a).max(0) as usize
}

/// Typer, et array fra Kotlin kan have, med pladserne for Get- og Release<Type>ArrayElements.
pub trait Item { const GET: usize; const RELEASE: usize; }
impl Item for u8 { const GET: usize = 184; const RELEASE: usize = 192; }
impl Item for u16 { const GET: usize = 185; const RELEASE: usize = 193; }
impl Item for i32 { const GET: usize = 187; const RELEASE: usize = 195; }
impl Item for f32 { const GET: usize = 189; const RELEASE: usize = 197; }

/// Et array fra Kotlin. Android flytter ikke store arrays, så dér er det uden kopi.
pub struct Array<T: Item> { env: Env, array: Obj, ptr: *mut T, pub len: usize, write: bool }
pub type Ints = Array<i32>;

impl<T: Item> Array<T> {
    pub unsafe fn open(env: Env, array: Obj, write: bool) -> Option<Array<T>> {
        if array.is_null() { return None; }
        let len = length(env, array);
        let f: extern "system" fn(Env, Obj, *mut u8) -> *mut T = std::mem::transmute(jni(env, T::GET));
        let ptr = f(env, array, std::ptr::null_mut());
        if ptr.is_null() { None } else { Some(Array { env, array, ptr, len, write }) }
    }
    pub fn get(&self) -> &[T] { unsafe { from_raw_parts(self.ptr, self.len) } }
    pub fn get_mut(&mut self) -> &mut [T] { unsafe { from_raw_parts_mut(self.ptr, self.len) } }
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
pub struct Stop { env: Env, ask: Obj, method: Obj, steps: u32, pub yes: bool }

impl Stop {
    pub unsafe fn new(env: Env, ask: Obj) -> Option<Stop> {
        if ask.is_null() { return None; }
        let class: extern "system" fn(Env, Obj) -> Obj = std::mem::transmute(jni(env, GET_OBJECT_CLASS));
        let find: extern "system" fn(Env, Obj, *const c_char, *const c_char) -> Obj = std::mem::transmute(jni(env, GET_METHOD_ID));
        let drop: extern "system" fn(Env, Obj) = std::mem::transmute(jni(env, DELETE_LOCAL_REF));
        let c = class(env, ask);
        let method = find(env, c, c"getAsBoolean".as_ptr(), c"()Z".as_ptr());
        drop(env, c);
        if method.is_null() { None } else { Some(Stop { env, ask, method, steps: 0, yes: false }) }
    }
    pub fn now(&mut self) -> bool {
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
    pub fn often(&mut self) -> bool {
        self.steps += 1;
        if self.steps & 1023 == 0 { self.now() } else { self.yes }
    }
}
