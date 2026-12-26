//! The three functions the app calls. Text goes both ways as UTF-8 in byte arrays.

use std::panic::{catch_unwind, AssertUnwindSafe};
use std::path::PathBuf;
use std::sync::Mutex;

use jni_sys::{jbyteArray, jclass, jlong, jsize, JNIEnv};

use crate::Engine;

/// # Safety
/// `env` and `a` come from the Java VM.
unsafe fn bytes(env: *mut JNIEnv, a: jbyteArray) -> Vec<u8> {
    let f = &**env;
    let (Some(len), Some(copy)) = (f.GetArrayLength, f.GetByteArrayRegion) else { return Vec::new() };
    let mut v = vec![0u8; usize::try_from(len(env, a)).unwrap_or(0)];
    copy(env, a, 0, v.len() as jsize, v.as_mut_ptr().cast());
    v
}

/// # Safety
/// `env` comes from the Java VM.
unsafe fn array(env: *mut JNIEnv, v: &[u8]) -> jbyteArray {
    let f = &**env;
    let (Some(new), Some(set)) = (f.NewByteArray, f.SetByteArrayRegion) else { return std::ptr::null_mut() };
    let a = new(env, v.len() as jsize);
    if !a.is_null() {
        set(env, a, 0, v.len() as jsize, v.as_ptr().cast());
    }
    a
}

/// # Safety
/// Called by the Java VM.
#[no_mangle]
pub unsafe extern "system" fn Java_com_arcioth_tntron_ext_Engine_open(env: *mut JNIEnv, _: jclass, dir: jbyteArray) -> jlong {
    let dir = PathBuf::from(String::from_utf8_lossy(&bytes(env, dir)).into_owned());
    catch_unwind(|| Box::into_raw(Box::new(Mutex::new(Engine::open(&dir)))) as jlong).unwrap_or(0)
}

/// # Safety
/// `engine` was returned by `open` and not closed yet.
#[no_mangle]
pub unsafe extern "system" fn Java_com_arcioth_tntron_ext_Engine_call(env: *mut JNIEnv, _: jclass, engine: jlong, question: jbyteArray) -> jbyteArray {
    let q = bytes(env, question);
    let e = &*(engine as *const Mutex<Engine>);
    let a = catch_unwind(AssertUnwindSafe(|| e.lock().unwrap_or_else(std::sync::PoisonError::into_inner).call(&q)));
    array(env, &a.unwrap_or_else(|_| br#"{"error":"the engine stumbled"}"#.to_vec()))
}

/// # Safety
/// `engine` was returned by `open`; nobody uses it any more.
#[no_mangle]
pub unsafe extern "system" fn Java_com_arcioth_tntron_ext_Engine_close(_: *mut JNIEnv, _: jclass, engine: jlong) {
    drop(Box::from_raw(engine as *mut Mutex<Engine>));
}
